<div align="center">



<img src="docs/assets/lostlens-icon.png" width="140" alt="LostLens App Icon">



\# LostLens



\### Find what you've lost.



An Android app that helps you locate lost objects using \*\*color detection\*\*, \*\*reference-image similarity\*\*, and \*\*on-device computer vision\*\*.



\[!\[Android](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android\&logoColor=white)](https://developer.android.com/)

\[!\[Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin\&logoColor=white)](https://kotlinlang.org/)

\[!\[CameraX](https://img.shields.io/badge/CameraX-Live%20Camera-4285F4)](https://developer.android.com/media/camera/camerax)

\[!\[MediaPipe](https://img.shields.io/badge/MediaPipe-Image%20Embedding-00A67E)](https://developers.google.com/mediapipe)

\[!\[Release](https://img.shields.io/badge/Release-v0.1.0-blue)](https://github.com/mofaegh/LostLens/releases)



</div>



\---



\## Overview



\*\*LostLens\*\* is a camera-based Android application designed to help users find misplaced everyday objects.



Instead of requiring the user to choose from a predefined list of object classes, LostLens works from simple visual clues:



\- an approximate \*\*color\*\*

\- a \*\*reference photo\*\*

\- or both together



The app analyzes the live camera feed and highlights candidate regions directly on screen.



\---



\## Screenshots



<table>

&#x20; <tr>

&#x20;   <td align="center">

&#x20;     <img src="docs/screenshots/01-home.png" width="210"><br>

&#x20;     <b>Home</b>

&#x20;   </td>

&#x20;   <td align="center">

&#x20;     <img src="docs/screenshots/02-color-search.png" width="210"><br>

&#x20;     <b>Color Search</b>

&#x20;   </td>

&#x20;   <td align="center">

&#x20;     <img src="docs/screenshots/03-photo-search.png" width="210"><br>

&#x20;     <b>Photo Search</b>

&#x20;   </td>

&#x20;   <td align="center">

&#x20;     <img src="docs/screenshots/04-color-photo-search.png" width="210"><br>

&#x20;     <b>Color + Photo</b>

&#x20;   </td>

&#x20; </tr>

</table>



\---



\## Search Modes



\### 🎨 Color Search



The user selects an approximate color.



LostLens converts camera samples to HSV color space, detects matching pixels, groups connected regions, and highlights the strongest candidate.



```text

Selected Color

&#x20;     ↓

HSV Matching

&#x20;     ↓

Connected Components

&#x20;     ↓

Candidate Region

&#x20;     ↓

Bounding Box

