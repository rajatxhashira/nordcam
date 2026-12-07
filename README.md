# NordCam – Phase 1 (architecture + capture pipeline)

Status: written but NOT compiled or run on a device. Expect a few build errors to fix on first sync.

## Build and run
1. Android Studio (Ladybug or newer), File > Open > this folder; let it sync (it creates the Gradle wrapper).
2. Nord 5: Settings > About > tap Build number x7 > Developer options > USB debugging on.
3. Plug in, Run 'app'. Photos land in Pictures/NordCam.
4. Unit tests: `./gradlew testDebugUnitTest`

## Architecture
camera/      CameraCapabilities (runtime query), CameraController (Camera2 session, ZSL ring, bracket burst),
             BurstPlanner (pure, tested), FrameRingBuffer, Frame
processing/  ToneMapper (tested), FrameMerger (CPU reference fusion)
storage/     MediaStoreSaver
ui/          CameraViewModel (state machine), CameraScreen (Compose + TextureView)

Flow: shutter -> best ring frame becomes reference (zero shutter lag) -> captureBurst of manual-exposure
brackets (-2EV x2, 0EV, +1.5EV; Night = 8 x up to 125 ms) -> exposure-normalised fusion in linear light with
ghost rejection -> tone curve -> vibrance -> rotate -> JPEG via MediaStore.

## Deviations from the prompt (deliberate)
- Camera2 directly, not CameraX: CameraX cannot set different exposure per frame in one burst.
- Merger is a CPU reference; 12 MP will likely take several seconds, so the 2.5 s target is NOT met yet.
  It exists to fix the math; the GPU/NDK port is Phase 2.
- Output is sRGB JPEG for now; Display P3 + HEIC + DNG come with Phase 2.

## Not built yet (Phase 2)
Tile alignment, Deep-Fusion detail pass, spatial NR, adaptive sharpening, segmentation (sky/skin/foliage),
local tone mapping, face-aware AWB, GPU preview LUT, gyro check + countdown for Night, tap-to-focus, histogram,
lens switching, Photographic Styles. Portrait and Video: waiting for your go-ahead.

## Tuning guide (current parameters)
| Parameter | Where | Default | Effect |
|---|---|---|---|
| shadowLift | ToneMapper.Params | 0.30 | brightens darks; 0 = off |
| shoulderKnee | ToneMapper.Params | 0.70 | lower = earlier highlight roll-off |
| contrast | ToneMapper.Params | 0.12 | S-curve strength |
| blackPoint | ToneMapper.Params | 0.006 | lifted black floor |
| vibrance | FrameMerger | 0.25 | boost for low-chroma pixels, damped on skin hues |
| ghostThreshold | FrameMerger | 0.35 | lower = more aggressive ghost rejection |
| NORMAL_EVS | BurstPlanner | -2,-2,0,0,+1.5 | bracket spread |
| MAX_HANDHELD_NS | BurstPlanner | 33 ms | longest exposure for non-night long frame |
| NIGHT_FRAME_NS | BurstPlanner | 125 ms | per-frame night exposure |

## Limitations vs Apple
No ISP/RAW-domain pipeline access for third-party apps on OxygenOS, no Neural Engine, YUV input already
processed by the vendor ISP. Result will be iPhone-like, not identical.

## Get the APK without installing Android Studio
1. Create an empty GitHub repo, upload this folder's contents (keep the .github folder).
2. Open the Actions tab > "Build APK" > wait ~5 min (it also runs the unit tests).
3. Download the `NordCam-debug-apk` artifact, unzip, copy app-debug.apk to the phone, tap to install
   (allow "install unknown apps" for your file manager).
