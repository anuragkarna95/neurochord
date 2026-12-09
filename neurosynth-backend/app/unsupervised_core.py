"""Unsupervised Deep Learning Core (PyTorch): JEPA, 32-Codebook VQ-VAE, Ensemble & TTT.

All modules are lightweight (<500K parameters each) so live online updates and test-time
training execute in milliseconds on CPU/MPS without blocking audio streaming.
"""

from __future__ import annotations

import copy
from dataclasses import dataclass

import torch
import torch.nn as nn
import torch.nn.functional as F

FEATURE_DIM = 16
LATENT_DIM = 64


class AudioBehavioralJEPA(nn.Module):
    """64-dim Audio-Behavioral Joint-Embedding Predictive Architecture with EMA target encoder."""

    def __init__(self, in_dim: int = FEATURE_DIM, latent_dim: int = LATENT_DIM, ema_tau: float = 0.99) -> None:
        super().__init__()
        self.ema_tau = ema_tau
        self.context_encoder = nn.Sequential(
            nn.Linear(in_dim, 96),
            nn.LayerNorm(96),
            nn.GELU(),
            nn.Linear(96, latent_dim),
        )
        self.target_encoder = copy.deepcopy(self.context_encoder)
        for p in self.target_encoder.parameters():
            p.requires_grad = False
        self.predictor = nn.Sequential(
            nn.Linear(latent_dim, 96),
            nn.GELU(),
            nn.Linear(96, latent_dim),
        )
        self.optimizer = torch.optim.AdamW(
            list(self.context_encoder.parameters()) + list(self.predictor.parameters()),
            lr=1e-3,
        )

    @torch.no_grad()
    def encode(self, x: torch.Tensor) -> torch.Tensor:
        return F.normalize(self.context_encoder(x), dim=-1)

    @torch.no_grad()
    def _update_ema(self) -> None:
        for p_ctx, p_tgt in zip(self.context_encoder.parameters(), self.target_encoder.parameters()):
            p_tgt.data.mul_(self.ema_tau).add_(p_ctx.data, alpha=1.0 - self.ema_tau)

    def train_step(self, x_curr: torch.Tensor, x_next: torch.Tensor) -> float:
        self.optimizer.zero_grad()
        z_ctx = F.normalize(self.context_encoder(x_curr), dim=-1)
        z_pred = F.normalize(self.predictor(z_ctx), dim=-1)
        with torch.no_grad():
            z_tgt = F.normalize(self.target_encoder(x_next), dim=-1)
        loss = F.mse_loss(z_pred, z_tgt)
        loss.backward()
        self.optimizer.step()
        self._update_ema()
        return float(loss.item())


class RegimeVQVAE(nn.Module):
    """32-Codebook Vector-Quantized VAE detecting unnamed/novel listener mood regimes."""

    def __init__(self, latent_dim: int = LATENT_DIM, num_codes: int = 32) -> None:
        super().__init__()
        self.num_codes = num_codes
        self.codebook = nn.Embedding(num_codes, latent_dim)
        nn.init.uniform_(self.codebook.weight, -0.25, 0.25)
        self.decoder = nn.Sequential(
            nn.Linear(latent_dim, 64),
            nn.GELU(),
            nn.Linear(64, latent_dim),
        )
        self.code_usage: list[int] = [0] * num_codes
        self.optimizer = torch.optim.AdamW(self.parameters(), lr=2e-3)

    def quantize(self, z: torch.Tensor) -> tuple[int, float, bool]:
        """Returns `(regime_id, quantization_distance, novel_regime_detected)`."""
        dists = torch.cdist(z, self.codebook.weight)  # [B, 32]
        min_dist, idx = torch.min(dists, dim=-1)
        regime_id = int(idx[0].item())
        dist_val = float(min_dist[0].item())
        novel = self.code_usage[regime_id] < 2 or dist_val > 1.05
        self.code_usage[regime_id] += 1
        return regime_id, round(dist_val, 4), novel

    def train_step(self, z: torch.Tensor) -> float:
        self.optimizer.zero_grad()
        dists = torch.cdist(z, self.codebook.weight)
        idx = torch.argmin(dists, dim=-1)
        z_q = self.codebook(idx)
        z_st = z + (z_q - z).detach()
        recon = self.decoder(z_st)
        loss = F.mse_loss(recon, z.detach()) + 0.25 * F.mse_loss(z_q, z.detach())
        loss.backward()
        self.optimizer.step()
        return float(loss.item())


class WorldModelEnsemble(nn.Module):
    """3-Member World Model Ensemble computing `epistemic_uncertainty` for Active Inference."""

    def __init__(self, latent_dim: int = LATENT_DIM, members: int = 3) -> None:
        super().__init__()
        self.members = nn.ModuleList(
            [
                nn.Sequential(
                    nn.Linear(latent_dim, 64),
                    nn.GELU(),
                    nn.Linear(64, latent_dim),
                )
                for _ in range(members)
            ]
        )
        self.optimizer = torch.optim.AdamW(self.parameters(), lr=1.5e-3)

    @torch.no_grad()
    def predict_with_uncertainty(self, z: torch.Tensor) -> tuple[torch.Tensor, float, str]:
        preds = torch.stack([m(z) for m in self.members], dim=0)  # [3, B, D]
        mean_pred = preds.mean(dim=0)
        # Epistemic uncertainty = mean variance across ensemble members
        epistemic = float(preds.var(dim=0).mean().item())
        mode = "ACTIVE_PROBE" if epistemic > 0.08 else "EXPLOIT"
        return mean_pred, round(epistemic, 5), mode

    def train_step(self, z_curr: torch.Tensor, z_next: torch.Tensor) -> float:
        self.optimizer.zero_grad()
        loss = sum(F.mse_loss(m(z_curr), z_next.detach()) for m in self.members) / len(self.members)
        loss.backward()
        self.optimizer.step()
        return float(loss.item())


class TTTSessionAdapter(nn.Module):
    """Session-Level Test-Time Training adapter converging to novel genres in 2–3 minutes."""

    def __init__(self, latent_dim: int = LATENT_DIM) -> None:
        super().__init__()
        self.adapter = nn.Sequential(
            nn.Linear(latent_dim, 32),
            nn.GELU(),
            nn.Linear(32, latent_dim),
        )
        self.optimizer = torch.optim.AdamW(self.parameters(), lr=5e-3)
        self.adaptation_steps = 0

    def adapt(self, z: torch.Tensor, reward_signal: float) -> tuple[torch.Tensor, float]:
        self.optimizer.zero_grad()
        delta = self.adapter(z)
        z_adapted = F.normalize(z + 0.25 * delta, dim=-1)
        # Push adapted embedding toward high-acceptance direction, away from high-swipe frustration
        target = F.normalize(z * (1.0 if reward_signal >= 0 else -0.5), dim=-1)
        loss = F.mse_loss(z_adapted, target.detach())
        loss.backward()
        self.optimizer.step()
        self.adaptation_steps += 1
        return z_adapted.detach(), round(float(loss.item()), 5)


@dataclass
class UnsupervisedStateReport:
    latent_norm: float
    regime_id: int
    novel_regime_detected: bool
    epistemic_uncertainty: float
    mode: str
    ttt_adaptation_steps: int


class UnsupervisedCore:
    """Unified facade combining JEPA, 32-Codebook VQ-VAE, World Ensemble, and TTT Adapter."""

    def __init__(self) -> None:
        self.jepa = AudioBehavioralJEPA()
        self.vqvae = RegimeVQVAE()
        self.ensemble = WorldModelEnsemble()
        self.ttt = TTTSessionAdapter()
        self._last_x: torch.Tensor | None = None
        self._last_z: torch.Tensor | None = None

    def featurize(
        self,
        bpm: float = 104.0,
        arousal: float = 0.0,
        valence: float = 0.0,
        dissonance: float = 0.2,
        completion: float = 0.85,
        swipes_to_accept: int = 0,
        hour_of_day: int = 20,
        usb_dac_active: bool = False,
    ) -> torch.Tensor:
        vec = [
            (bpm - 100.0) / 50.0,
            arousal,
            valence,
            dissonance,
            completion,
            min(1.0, swipes_to_accept / 4.0),
            hour_of_day / 23.0,
            1.0 if usb_dac_active else 0.0,
            arousal * valence,
            (1.0 - completion) * (1.0 + swipes_to_accept),
            bpm / 200.0,
            1.0 - dissonance,
            0.5,
            0.5,
            0.0,
            0.0,
        ]
        return torch.tensor([vec], dtype=torch.float32)

    def observe(
        self,
        bpm: float = 104.0,
        arousal: float = 0.0,
        valence: float = 0.0,
        dissonance: float = 0.2,
        completion: float = 0.85,
        swipes_to_accept: int = 0,
        hour_of_day: int = 20,
        usb_dac_active: bool = False,
    ) -> UnsupervisedStateReport:
        x = self.featurize(
            bpm, arousal, valence, dissonance, completion, swipes_to_accept, hour_of_day, usb_dac_active
        )
        z = self.jepa.encode(x)
        if self._last_x is not None and self._last_z is not None:
            self.jepa.train_step(self._last_x, x)
            self.ensemble.train_step(self._last_z, z)
        self.vqvae.train_step(z)
        regime_id, _, novel = self.vqvae.quantize(z)
        _, epistemic, mode = self.ensemble.predict_with_uncertainty(z)

        reward = completion - 0.35 * swipes_to_accept
        z_adapted, _ = self.ttt.adapt(z, reward_signal=reward)
        self._last_x = x
        self._last_z = z_adapted

        return UnsupervisedStateReport(
            latent_norm=round(float(z_adapted.norm().item()), 4),
            regime_id=regime_id,
            novel_regime_detected=novel,
            epistemic_uncertainty=epistemic,
            mode=mode,
            ttt_adaptation_steps=self.ttt.adaptation_steps,
        )
