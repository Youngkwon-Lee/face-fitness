# App Review reply draft — Face Fitness 1.0.0 (3), 2026-11-18

Submission `d832a2d8-1d5e-427d-9bcf-09d40448d73a`, Guideline 2.1 Information Needed (face data, TrueDepth API).
Draft only. Not sent until the owner approves.

---

Hello App Review team,

Thank you for the review. Below are our answers about face data and the TrueDepth API. In short: face data is processed on the device in real time only. It is never stored, transmitted, logged or shared, and it is not used for identification.

**1. What face data and TrueDepth information does the app collect?**

When the user turns on the optional mirror (거울 켜기) during a guided exercise, the app runs an ARKit face-tracking session (`ARFaceTrackingConfiguration`) with the front TrueDepth camera. From each `ARFaceAnchor` it reads:
- the face mesh geometry (`ARFaceAnchor.geometry`), used only to draw the wireframe mirror on screen, and
- a few blend-shape coefficients (brow inner/outer up, eye blink, mouth smile, mouth pucker, mouth funnel, jaw open), used only to estimate how many facial-exercise movement cycles the user completed.

The app does not capture or save photos, video, depth maps or camera frames. It does not create a face template, does not recognize or authenticate identity, and does not infer health conditions.

**2. Purpose, use, sharing, retention, deletion and storage**

- Purpose: show a live face-mesh mirror and an estimated repetition count for the current exercise.
- Use: values are read from each ARKit frame in memory, used for that frame, and discarded. Face tracking stops when the user turns the mirror off, leaves the exercise screen, or the app goes to the background.
- Storage: none. Face geometry and blend-shape coefficients are never written to disk, sent over the network, or logged.
- Retention: none beyond the current frame in memory.
- Deletion: nothing to delete, because nothing is stored. The app only stores workout history the user saves (date, routine, duration, completed steps, optional count totals), on the device only, excluded from backups, and deletable in 설정.

**3. Third parties and storage location**

Face data is not shared with anyone, including the developer. The app has no backend, account, advertising, analytics, tracking or third-party SDK. Face data never leaves the device.

**4. How long is face data retained?**

It is not retained. Each frame's values are discarded right after use and are gone when face tracking stops.

**5. Where the privacy policy covers this**

Privacy policy (also available in the app under 설정):
https://github.com/Youngkwon-Lee/face-fitness/blob/03d676f51583b476cbce4d8495aefc89ef74b8f2/docs/app-store/privacy-policy.md

The "카메라" (Camera) section covers collection, use, disclosure, sharing and retention of face data. The "기기에 저장하는 정보" (Information stored on the device) and "보관 및 삭제" (Retention and deletion) sections confirm that no face data is stored and that nothing is sent to the developer or third parties.

**6. Quoted text from the privacy policy**

From "카메라" (Camera):

> 운동 화면에서 사용자가 거울을 켤 때만 전면 카메라를 사용합니다. 지원 기기에서는 Apple ARKit으로 얼굴 메쉬와 표정 변화를 기기 안에서 실시간 처리해 메쉬와 움직임의 추정 횟수를 표시합니다. 얼굴 식별·인증·진단에 사용하지 않습니다. 사진·영상·깊이·얼굴 메쉬·표정 계수는 저장하거나 전송하지 않습니다. 카메라를 끄면 처리를 중지합니다.

English translation: "The front camera is used only when the user turns on the mirror on the exercise screen. On supported devices, Apple ARKit processes the face mesh and expression changes on the device in real time to display the mesh and an estimated count of movements. It is not used for face identification, authentication or diagnosis. Photos, video, depth, face mesh and expression coefficients are not stored or transmitted. Processing stops when the camera is turned off."

From "기기에 저장하는 정보" (Information stored on the device):

> 로그인, 광고, 추적, 분석 SDK와 서버 동기화를 사용하지 않습니다. 앱이 이 정보를 개발자나 제3자 서버로 전송하지 않습니다.

English translation: "The app does not use login, advertising, tracking or analytics SDKs, or server sync. The app does not send this information to the developer's or any third party's servers."

Thank you,
Youngkwon Lee
