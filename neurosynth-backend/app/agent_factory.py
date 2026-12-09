"""Gemini 4 Hydrogen Meta-Orchestrator & PyTorch Neural Micro-Agent Factory.

Manages up to 8 lightweight PyTorch neural micro-agents (<500K params each, AdamW, SQLite
`AgentRegistry`, `.pt` checkpoints):
- 4 Permanent agents: `skip_gru` (GRU), `eeg_cnn` (1D-CNN), `burnout_mlp` (Residual MLP),
  `dsp_tuner_mlp` (Residual MLP conditioned on HardwareProfile).
- Up to 4 Ephemeral Specialists spawned, trained, queried, and disposed autonomously by
  Hydrogen via tool calls.
- Frustration Penalty in Loss Function: every extra horizontal Play-Next swipe or <15s skip
  applies an escalating negative reward so models converge toward 0-swipe / 1-swipe acceptance.
"""

from __future__ import annotations

import sqlite3
import time
from pathlib import Path
from typing import Any

import torch
import torch.nn as nn
import torch.nn.functional as F

MAX_TOTAL_AGENTS = 8
MAX_EPHEMERAL_AGENTS = 4


class SkipGRUAgent(nn.Module):
    """Predicts track acceptance probability & penalizes multi-swipe frustration."""

    def __init__(self, in_dim: int = 8, hidden: int = 32) -> None:
        super().__init__()
        self.gru = nn.GRU(in_dim, hidden, batch_first=True)
        self.head = nn.Linear(hidden, 1)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        if x.dim() == 2:
            x = x.unsqueeze(1)
        out, _ = self.gru(x)
        return torch.sigmoid(self.head(out[:, -1, :]))


class EegCnnAgent(nn.Module):
    """1D-CNN predicting 5-band cortical probabilities (bootstrappable from OpenNeuro MET/NMED-T)."""

    def __init__(self, in_channels: int = 1, seq_len: int = 16) -> None:
        super().__init__()
        self.net = nn.Sequential(
            nn.Conv1d(in_channels, 16, kernel_size=3, padding=1),
            nn.GELU(),
            nn.Conv1d(16, 16, kernel_size=3, padding=1),
            nn.GELU(),
            nn.AdaptiveAvgPool1d(1),
            nn.Flatten(),
            nn.Linear(16, 5),
        )

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        if x.dim() == 2:
            x = x.unsqueeze(1)
        return F.softmax(self.net(x), dim=-1)


class ResidualMlpAgent(nn.Module):
    """Lightweight Residual MLP (<50K params) for burnout, hardware-aware DSP, and ephemeral specialists."""

    def __init__(self, in_dim: int = 8, hidden: int = 48, out_dim: int = 4) -> None:
        super().__init__()
        self.inp = nn.Linear(in_dim, hidden)
        self.block = nn.Sequential(
            nn.LayerNorm(hidden),
            nn.GELU(),
            nn.Linear(hidden, hidden),
            nn.GELU(),
        )
        self.out = nn.Linear(hidden, out_dim)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        h = self.inp(x)
        h = h + self.block(h)
        return torch.tanh(self.out(h))


class AgentFactory:
    """SQLite-backed PyTorch Neural Micro-Agent Registry & Lifecycle Manager."""

    def __init__(
        self,
        db_path: str | Path = "data/agent_registry.db",
        ckpt_dir: str | Path = "data/checkpoints",
    ) -> None:
        self.db_path = Path(db_path)
        self.ckpt_dir = Path(ckpt_dir)
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.ckpt_dir.mkdir(parents=True, exist_ok=True)
        self.models: dict[str, nn.Module] = {}
        self.optimizers: dict[str, torch.optim.Optimizer] = {}
        self._init_db()
        self._bootstrap_permanent_agents()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS agent_registry (
                    name TEXT PRIMARY KEY,
                    arch TEXT NOT NULL,
                    purpose TEXT NOT NULL,
                    is_permanent INTEGER NOT NULL,
                    param_count INTEGER NOT NULL,
                    train_steps INTEGER DEFAULT 0,
                    last_loss REAL DEFAULT 0.0,
                    checkpoint_path TEXT,
                    created_at_ms INTEGER NOT NULL
                )
                """
            )

    def _register_model(self, name: str, arch: str, purpose: str, model: nn.Module, permanent: bool) -> None:
        ckpt = self.ckpt_dir / f"{name}.pt"
        if ckpt.exists():
            try:
                model.load_state_dict(torch.load(ckpt, map_location="cpu", weights_only=True))
            except Exception:
                pass
        else:
            torch.save(model.state_dict(), ckpt)

        self.models[name] = model
        self.optimizers[name] = torch.optim.AdamW(model.parameters(), lr=2e-3)
        param_count = sum(p.numel() for p in model.parameters())
        assert param_count < 500_000, f"Agent {name} exceeds 500K param cap: {param_count}"

        with self._connect() as conn:
            conn.execute(
                """
                INSERT OR IGNORE INTO agent_registry (
                    name, arch, purpose, is_permanent, param_count, checkpoint_path, created_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (name, arch, purpose, 1 if permanent else 0, param_count, str(ckpt), int(time.time() * 1000)),
            )

    def _bootstrap_permanent_agents(self) -> None:
        self._register_model("skip_gru", "GRU", "Low-frustration acceptance & swipe-penalty predictor", SkipGRUAgent(), True)
        self._register_model("eeg_cnn", "1D-CNN", "Audio-to-5-band cortical EEG estimator", EegCnnAgent(), True)
        self._register_model("burnout_mlp", "ResidualMLP", "Hedonic satiation & burnout slope detector", ResidualMlpAgent(8, 48, 1), True)
        self._register_model("dsp_tuner_mlp", "ResidualMLP", "HardwareProfile-conditioned audiophile DSP tuner", ResidualMlpAgent(8, 48, 4), True)

    def list_agents(self) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute("SELECT * FROM agent_registry ORDER BY is_permanent DESC, created_at_ms ASC").fetchall()
        return [dict(r) for r in rows]

    def spawn_neural_agent(self, name: str, purpose: str, out_dim: int = 2) -> dict[str, Any]:
        clean = name.strip().lower().replace(" ", "_")
        if clean in self.models:
            return {"status": "exists", "name": clean, "active_count": len(self.models)}
        ephemeral_count = sum(1 for a in self.list_agents() if not a["is_permanent"])
        if ephemeral_count >= MAX_EPHEMERAL_AGENTS or len(self.models) >= MAX_TOTAL_AGENTS:
            return {
                "status": "cap_reached",
                "message": f"Max {MAX_TOTAL_AGENTS} agents ({MAX_EPHEMERAL_AGENTS} ephemeral) reached.",
                "active_count": len(self.models),
            }
        model = ResidualMlpAgent(in_dim=8, hidden=32, out_dim=max(1, min(8, out_dim)))
        self._register_model(clean, "ResidualMLP-Ephemeral", purpose, model, permanent=False)
        return {"status": "spawned", "name": clean, "purpose": purpose, "active_count": len(self.models)}

    def train_neural_agent(
        self,
        name: str,
        features: list[float],
        swipes_to_accept: int = 0,
        completion_ratio: float = 0.85,
        skip_latency_ms: int | None = None,
    ) -> dict[str, Any]:
        if name not in self.models:
            return {"status": "not_found", "name": name}
        model = self.models[name]
        opt = self.optimizers[name]
        padded = (features + [0.0] * 8)[:8]
        x = torch.tensor([padded], dtype=torch.float32)

        # Frustration Penalty in Loss Function:
        # Escalating penalty for extra Play-Next swipes or <15s fast skips.
        fast_skip = skip_latency_ms is not None and skip_latency_ms < 15_000
        frustration_penalty = 0.35 * max(0, swipes_to_accept) + (0.65 if fast_skip else 0.0)
        acceptance_target = max(0.0, min(1.0, completion_ratio - frustration_penalty))

        opt.zero_grad()
        out = model(x)
        if name == "skip_gru":
            target = torch.tensor([[acceptance_target]], dtype=torch.float32)
            loss = F.binary_cross_entropy(out.clamp(1e-5, 1.0 - 1e-5), target) + 0.15 * frustration_penalty * out.mean()
        elif name == "eeg_cnn":
            target = torch.tensor([[0.10, 0.25, 0.30, 0.20, 0.15]], dtype=torch.float32)
            loss = F.mse_loss(out, target)
        else:
            target = torch.full_like(out, acceptance_target * 2.0 - 1.0)
            loss = F.mse_loss(out, target) + 0.10 * frustration_penalty * out.abs().mean()
        loss.backward()
        opt.step()

        ckpt = self.ckpt_dir / f"{name}.pt"
        torch.save(model.state_dict(), ckpt)
        loss_val = round(float(loss.item()), 5)
        with self._connect() as conn:
            conn.execute(
                "UPDATE agent_registry SET train_steps = train_steps + 1, last_loss = ? WHERE name = ?",
                (loss_val, name),
            )
        return {
            "status": "trained",
            "name": name,
            "loss": loss_val,
            "frustration_penalty": round(frustration_penalty, 3),
            "acceptance_target": round(acceptance_target, 3),
        }

    def query_neural_agents(self, features: list[float]) -> dict[str, Any]:
        padded = (features + [0.0] * 8)[:8]
        x = torch.tensor([padded], dtype=torch.float32)
        outputs: dict[str, Any] = {}
        with torch.no_grad():
            for name, model in self.models.items():
                if name == "eeg_cnn":
                    x16 = torch.tensor([(features + [0.0] * 16)[:16]], dtype=torch.float32)
                    outputs[name] = [round(v, 4) for v in model(x16)[0].tolist()]
                else:
                    outputs[name] = [round(v, 4) for v in model(x)[0].tolist()]
        return {"agent_count": len(self.models), "predictions": outputs}

    def dispose_neural_agent(self, name: str) -> dict[str, Any]:
        with self._connect() as conn:
            row = conn.execute("SELECT is_permanent, checkpoint_path FROM agent_registry WHERE name = ?", (name,)).fetchone()
            if row is None:
                return {"status": "not_found", "name": name}
            if row["is_permanent"]:
                return {"status": "protected", "name": name, "message": "Permanent agents cannot be disposed."}
            conn.execute("DELETE FROM agent_registry WHERE name = ?", (name,))
            if row["checkpoint_path"]:
                Path(row["checkpoint_path"]).unlink(missing_ok=True)
        self.models.pop(name, None)
        self.optimizers.pop(name, None)
        return {"status": "disposed", "name": name, "active_count": len(self.models)}
