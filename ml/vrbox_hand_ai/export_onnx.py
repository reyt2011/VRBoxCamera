"""Export a trained checkpoint to ONNX."""
import argparse
from pathlib import Path
import torch
from model import VRBoxHandAI


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=Path("vrbox_hand_ai.onnx"))
    args = parser.parse_args()
    checkpoint = torch.load(args.checkpoint, map_location="cpu", weights_only=True)
    model = VRBoxHandAI().eval()
    model.load_state_dict(checkpoint["model"])
    dummy = torch.zeros(1, 3, 256, 256)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    torch.onnx.export(
        model, dummy, str(args.output),
        input_names=["image"],
        output_names=["heatmaps", "presence", "handedness"],
        dynamic_axes={"image": {0: "batch"}, "heatmaps": {0: "batch"},
                      "presence": {0: "batch"}, "handedness": {0: "batch"}},
        opset_version=17, do_constant_folding=True,
    )
    print(f"Exported: {args.output}")


if __name__ == "__main__":
    main()
