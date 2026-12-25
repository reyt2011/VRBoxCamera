"""Evaluate a trained VRBox Hand AI checkpoint on held-out annotations."""
import argparse
from pathlib import Path

import torch
from torch.utils.data import DataLoader

from model import VRBoxHandAI, decode_heatmaps
from train import HandDataset


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--annotations", required=True, type=Path)
    parser.add_argument("--checkpoint", required=True, type=Path)
    parser.add_argument("--batch-size", type=int, default=16)
    args = parser.parse_args()

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    dataset = HandDataset(args.annotations, augment=False)
    loader = DataLoader(dataset, batch_size=args.batch_size, shuffle=False)
    checkpoint = torch.load(args.checkpoint, map_location="cpu", weights_only=True)
    model = VRBoxHandAI().to(device).eval()
    model.load_state_dict(checkpoint["model"])

    total_error = 0.0
    correct_005 = 0
    visible = 0
    presence_tp = presence_fp = presence_fn = 0
    with torch.no_grad():
        for image, target_heat, weights, target_presence, _ in loader:
            image = image.to(device)
            pred_heat, pred_presence, _ = model(image)
            pred_points, _ = decode_heatmaps(pred_heat)
            target_points, _ = decode_heatmaps(target_heat.to(device))
            mask = weights.to(device) > 0
            errors = torch.linalg.vector_norm(pred_points - target_points, dim=-1)
            total_error += float(errors[mask].sum())
            correct_005 += int((errors[mask] < 0.05).sum())
            visible += int(mask.sum())

            predicted_present = pred_presence.sigmoid() >= 0.5
            expected_present = target_presence.to(device) >= 0.5
            presence_tp += int((predicted_present & expected_present).sum())
            presence_fp += int((predicted_present & ~expected_present).sum())
            presence_fn += int((~predicted_present & expected_present).sum())

    if visible == 0:
        raise SystemExit("Validation set contains no visible annotated landmarks.")
    precision = presence_tp / max(presence_tp + presence_fp, 1)
    recall = presence_tp / max(presence_tp + presence_fn, 1)
    print(f"visible_landmarks={visible}")
    print(f"mean_normalized_landmark_error={total_error / visible:.5f}")
    print(f"PCK@0.05={correct_005 / visible:.4f}")
    print(f"hand_presence_precision={precision:.4f}")
    print(f"hand_presence_recall={recall:.4f}")


if __name__ == "__main__":
    main()
