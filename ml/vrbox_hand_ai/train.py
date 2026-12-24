"""Train VRBox Hand AI.

Annotation JSON is an array of records:
{"image":"images/frame.jpg","hands":[
 {"handedness":"left","keypoints":[[x,y,visibility], ... 21 points]}
]}
Coordinates are normalized to the original image. Paths are relative to the JSON.
"""
import argparse
import json
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageEnhance
import torch
from torch import nn
from torch.utils.data import Dataset, DataLoader

from model import VRBoxHandAI

SIZE, HEAT, JOINTS, SIGMA = 256, 64, 21, 1.6


def letterbox(image, hands):
    """Resize without stretching and transform normalized points into padded canvas."""
    width, height = image.size
    scale = min(SIZE / width, SIZE / height)
    new_w, new_h = max(1, round(width * scale)), max(1, round(height * scale))
    resized = image.resize((new_w, new_h), Image.Resampling.BILINEAR)
    canvas = Image.new("RGB", (SIZE, SIZE), (0, 0, 0))
    off_x, off_y = (SIZE - new_w) // 2, (SIZE - new_h) // 2
    canvas.paste(resized, (off_x, off_y))
    transformed = []
    for hand in hands:
        points = []
        for p in hand["keypoints"][:JOINTS]:
            x, y = float(p[0]), float(p[1])
            visible = float(p[2]) if len(p) > 2 else 1.0
            points.append([(x * width * scale + off_x) / SIZE,
                           (y * height * scale + off_y) / SIZE, visible])
        transformed.append({"handedness": hand.get("handedness", "left"),
                            "keypoints": points})
    return canvas, transformed


def make_targets(hands):
    target = np.zeros((2, JOINTS, HEAT, HEAT), dtype=np.float32)
    weights = np.zeros((2, JOINTS), dtype=np.float32)
    presence = np.zeros((2,), dtype=np.float32)
    handedness = np.zeros((2,), dtype=np.float32)
    yy, xx = np.mgrid[0:HEAT, 0:HEAT]
    hands = sorted(hands, key=lambda h: float(h["keypoints"][0][0]))[:2]
    for slot, hand in enumerate(hands):
        if len(hand["keypoints"]) != JOINTS:
            raise ValueError("Every annotated hand must contain exactly 21 keypoints.")
        presence[slot] = 1.0
        handedness[slot] = 1.0 if hand.get("handedness", "left").lower() == "right" else 0.0
        for joint, point in enumerate(hand["keypoints"]):
            x, y = float(point[0]), float(point[1])
            visible = float(point[2]) if len(point) > 2 else 1.0
            if visible <= 0 or not (0 <= x <= 1 and 0 <= y <= 1):
                continue
            cx, cy = x * (HEAT - 1), y * (HEAT - 1)
            target[slot, joint] = np.exp(-((xx-cx)**2 + (yy-cy)**2) / (2*SIGMA**2))
            weights[slot, joint] = 1.0
    return target, weights, presence, handedness


class HandDataset(Dataset):
    def __init__(self, annotation_path: Path, augment: bool):
        self.root = annotation_path.parent
        self.records = json.loads(annotation_path.read_text(encoding="utf-8"))
        self.augment = augment

    def __len__(self):
        return len(self.records)

    def __getitem__(self, index):
        record = self.records[index]
        image = Image.open(self.root / record["image"]).convert("RGB")
        hands = record.get("hands", [])[:2]
        if self.augment and random.random() < 0.5:
            image = image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
            flipped = []
            for hand in hands:
                kp = [[1.0 - float(p[0]), float(p[1]), *(p[2:] or [1.0])]
                      for p in hand["keypoints"]]
                # Mirroring changes screen position, not anatomical handedness.
                flipped.append({"handedness": hand.get("handedness", "left"),
                                "keypoints": kp})
            hands = flipped
        image, hands = letterbox(image, hands)
        if self.augment and random.random() < 0.6:
            image = ImageEnhance.Brightness(image).enhance(random.uniform(0.75, 1.25))
            image = ImageEnhance.Contrast(image).enhance(random.uniform(0.8, 1.2))
        pixels = torch.from_numpy(np.asarray(image, dtype=np.float32).copy() / 255.0).permute(2, 0, 1)
        heat, weights, presence, side = make_targets(hands)
        return (pixels, torch.from_numpy(heat), torch.from_numpy(weights),
                torch.from_numpy(presence), torch.from_numpy(side))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--annotations", required=True, type=Path)
    parser.add_argument("--epochs", type=int, default=60)
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--lr", type=float, default=2e-4)
    parser.add_argument("--output", type=Path, default=Path("vrbox_hand_ai.pt"))
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--imagenet-init", action="store_true", help="Initialize MobileNetV3 with generic ImageNet weights.")
    args = parser.parse_args()

    torch.manual_seed(42)
    random.seed(42)
    np.random.seed(42)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    dataset = HandDataset(args.annotations, augment=True)
    if not len(dataset):
        raise SystemExit("Annotation file contains no samples.")
    loader = DataLoader(dataset, batch_size=args.batch_size, shuffle=True,
                        num_workers=args.workers, pin_memory=device.type == "cuda")
    model = VRBoxHandAI(imagenet_init=args.imagenet_init).to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=1e-4)
    heat_fn, presence_fn, side_fn = nn.MSELoss(reduction="none"), nn.BCEWithLogitsLoss(), nn.BCEWithLogitsLoss(reduction="none")

    for epoch in range(1, args.epochs + 1):
        model.train()
        sums = [0.0, 0.0, 0.0]
        for image, heat, weights, presence, side in loader:
            image, heat, weights = image.to(device), heat.to(device), weights.to(device)
            presence, side = presence.to(device), side.to(device)
            pred_heat, pred_presence, pred_side = model(image)
            mask = weights[:, :, :, None, None]
            raw_heat = heat_fn(pred_heat, heat)
            loss_heat = (raw_heat * mask).sum() / (mask.sum() * HEAT * HEAT).clamp_min(1.0)
            loss_presence = presence_fn(pred_presence, presence)
            raw_side = side_fn(pred_side, side)
            loss_side = (raw_side * presence).sum() / presence.sum().clamp_min(1.0)
            loss = loss_heat + 0.35 * loss_presence + 0.15 * loss_side
            optimizer.zero_grad(set_to_none=True)
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            optimizer.step()
            sums[0] += float(loss_heat.detach())
            sums[1] += float(loss_presence.detach())
            sums[2] += float(loss_side.detach())
        n = max(len(loader), 1)
        print(f"epoch {epoch:03d}/{args.epochs} heat={sums[0]/n:.5f} "
              f"presence={sums[1]/n:.5f} handedness={sums[2]/n:.5f}")

    args.output.parent.mkdir(parents=True, exist_ok=True)
    torch.save({"model": model.cpu().state_dict(), "input_size": SIZE,
                "heatmap_size": HEAT, "landmarks": JOINTS}, args.output)
    print(f"Saved checkpoint: {args.output}")


if __name__ == "__main__":
    main()
