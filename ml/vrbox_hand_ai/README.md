# VRBox Hand AI — research prototype

This folder contains the first trainable architecture for a native VRBoxCamera hand tracker. It is **not yet the app's active tracker** and no trained weights are included.

## Design

- MobileNetV3-Small encoder, selected as a compact mobile-oriented feature extractor.
- Lightweight convolutional decoder.
- 21 landmark heatmaps for each of two hand slots.
- Per-slot hand-presence and handedness outputs.
- Landmark coordinates are decoded separately from gesture recognition.
- Input uses aspect-preserving 256×256 letterboxing.

The first milestone is a full-frame two-hand landmark network. A later hand detector/ROI stage can be introduced if validation shows that full-frame heatmaps are inaccurate for small or distant hands.

## Dataset format

Use a JSON array with one record per image:

    [
      {
        "image": "images/frame_0001.jpg",
        "hands": [
          {
            "handedness": "left",
            "keypoints": [[0.42, 0.72, 1], "... exactly 21 points ..."]
          }
        ]
      }
    ]

Each hand must contain exactly 21 keypoints in MediaPipe-compatible landmark order (wrist, thumb joints, index, middle, ring, little finger). Every keypoint is [x, y, visibility], normalized to the original image. Use visibility=0 for unavailable or occluded points. Image paths are relative to the annotation JSON.

Hand slots are sorted by wrist x-coordinate. Handedness is anatomical side (left/right); horizontal image augmentation does not change anatomical side.

## Train

    python -m pip install -r ml/vrbox_hand_ai/requirements.txt
    python ml/vrbox_hand_ai/train.py --annotations data/train.json --epochs 60 --batch-size 16 --imagenet-init

The script saves a checkpoint. The optional --imagenet-init flag starts the MobileNetV3 encoder from generic ImageNet weights; it downloads those weights when first used. Start with a small, manually checked dataset, then expand it with varied lighting, skin tones, backgrounds, hand sizes, camera angles, motion blur, and partial occlusion. Split by recording/session, not adjacent frames, to avoid train/validation leakage.

Evaluate on a separate held-out annotation JSON (do not reuse training frames):

    python ml/vrbox_hand_ai/evaluate.py --annotations data/val.json --checkpoint vrbox_hand_ai.pt

The evaluator reports mean normalized landmark error, PCK@0.05, and hand-presence precision/recall.

## Export

    python ml/vrbox_hand_ai/export_onnx.py --checkpoint vrbox_hand_ai.pt --output vrbox_hand_ai.onnx

## Limitations

- No training dataset or pretrained VRBox weights are bundled.
- A low training loss does not prove good tracking. Keep a held-out validation set and report per-landmark error, missed-hand rate, false-positive rate, and latency on target phones.
- This is a research baseline. It has not been trained, benchmarked, converted for Android, or connected to the app yet.
- Do not remove the existing tracker until the replacement passes device tests.
