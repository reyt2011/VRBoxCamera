"""VRBox Hand AI: compact two-hand landmark model.

Input: RGB float tensor [B, 3, 256, 256], values in [0, 1].
Outputs: heatmaps [B, 2, 21, 64, 64], presence [B, 2], handedness [B, 2].
Hand slots are ordered left-to-right by wrist x-coordinate.
"""
import torch
from torch import nn
import torch.nn.functional as F
from torchvision.models import MobileNet_V3_Small_Weights, mobilenet_v3_small


class ConvNormAct(nn.Sequential):
    def __init__(self, in_ch: int, out_ch: int):
        super().__init__(
            nn.Conv2d(in_ch, out_ch, 3, padding=1, bias=False),
            nn.BatchNorm2d(out_ch),
            nn.Hardswish(inplace=True),
        )


class VRBoxHandAI(nn.Module):
    """MobileNetV3-Small encoder with a lightweight landmark heatmap decoder."""

    def __init__(self, imagenet_init: bool = False):
        super().__init__()
        weights = MobileNet_V3_Small_Weights.DEFAULT if imagenet_init else None
        self.encoder = mobilenet_v3_small(weights=weights).features
        self.reduce = ConvNormAct(576, 128)
        self.up1 = ConvNormAct(128, 96)
        self.up2 = ConvNormAct(96, 64)
        self.heatmap_head = nn.Conv2d(64, 42, 1)
        self.pool = nn.AdaptiveAvgPool2d(1)
        self.presence_head = nn.Linear(576, 2)
        self.handedness_head = nn.Linear(576, 2)

    def forward(self, image: torch.Tensor):
        features = self.encoder(image)
        pooled = self.pool(features).flatten(1)
        x = self.reduce(features)
        x = F.interpolate(x, size=(16, 16), mode="bilinear", align_corners=False)
        x = self.up1(x)
        x = F.interpolate(x, size=(32, 32), mode="bilinear", align_corners=False)
        x = self.up2(x)
        x = F.interpolate(x, size=(64, 64), mode="bilinear", align_corners=False)
        heatmaps = self.heatmap_head(x).reshape(-1, 2, 21, 64, 64)
        return heatmaps, self.presence_head(pooled), self.handedness_head(pooled)


def decode_heatmaps(heatmaps: torch.Tensor):
    """Return normalized xy landmarks and per-landmark peak confidence."""
    batch, hands, joints, height, width = heatmaps.shape
    flat = heatmaps.reshape(batch, hands, joints, -1)
    confidence, indices = flat.max(dim=-1)
    x = (indices % width).float() / max(width - 1, 1)
    y = (indices // width).float() / max(height - 1, 1)
    return torch.stack((x, y), dim=-1), confidence
