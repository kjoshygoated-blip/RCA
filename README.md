# Kartik Recorder (Fabric, Minecraft 26.3)

Press **K** in your world -> "● Recording..." -> press **K** again -> an `.mp4` appears in your instance folder.

## Get the .jar from GitHub
1. Create a new GitHub repository.
2. Upload everything from this folder (including the `.github` folder, `src`, `build.gradle`, `settings.gradle`, `gradle.properties`).
   - If `.github/workflows/build.yml` did not upload: on GitHub click **Add file -> Create new file**, type `.github/workflows/build.yml` as the name and paste the contents of `build.yml`.
3. Open the **Actions** tab -> wait for "Build mod" to finish (green check). You can also click **Run workflow**.
4. Open the finished run -> **Artifacts** -> download `kartik-recorder-jar` -> unzip -> `kartik-recorder-1.0.0.jar`.
5. Put the jar in your Horizon instance's `mods` folder (together with Fabric API for 26.3).

## Using it
- Join a world, press **K**. Press **K** again to stop.
- K does nothing while chat or a menu is open (so typing "k" is safe).
- The video is saved in the instance folder as `KartikRecording_<date>_<time>.mp4`.
- First launch: the mod downloads FFmpeg once (~150 MB) into `kartik-recorder/`. Wait for the "Ready!" message.
- Video only (no game sound yet).

## Settings
`config/kartik-recorder.properties` in the instance folder:
- `fps` (default 60)
- `quality` (default 17, lower = better + bigger files)
- `encoder` (`auto` picks your GPU encoder: NVIDIA/AMD/Intel, else CPU `libx264`)
- `output_folder` (empty = instance folder)

If something fails, check `kartik-recorder/last-recording.log`.
