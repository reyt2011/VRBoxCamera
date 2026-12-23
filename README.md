# VR Box Camera

Android app prototype for a phone-based VR Box camera viewer.

## Features
- Landscape split-screen camera preview layout.
- Switch between rear and front cameras.
- Select target recording quality: 1080p, 720p, or 480p (subject to device support).
- Record MP4 video, with microphone audio when permission is granted.

## Build
GitHub Actions builds a debug APK on every push to main and on manual workflow dispatch.

Dual-preview mode depends on the phone's CameraX camera-stream capabilities. Some devices may fall back to a single preview. This is an early prototype and has not yet been validated on physical devices.
