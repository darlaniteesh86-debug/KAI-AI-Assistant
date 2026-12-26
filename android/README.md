# JARVIS for Android · Phase 2

This is a native Kotlin app for Android 8.0+ (API 26), compiled and targeted at API 35. It lives alongside the independent web application. No web or Worker deployment is required to compile the app. The Vivo T4x 5G is within the OS target range, with device verification pending.

## Get the APK from your phone

1. Sign into GitHub in your browser. Open [JARVIS builds](https://github.com/darlaniteesh86-debug/KAI-AI-Assistant/actions?query=branch%3Afeature%2Fjarvis-android-phase2). Choose the latest successful **JARVIS Android** run on the Phase 2 branch.
2. Under **Artifacts**, download **JARVIS-voice** within seven days. Extract the ZIP using Files and open **app-debug.apk**.
3. If prompted, allow installation from that file manager just for this install. Restore the permission afterwards. Keep Play Protect enabled. Only use your trusted build.
4. Open **JARVIS**. Try a typed question. For example, ask for three study ideas, then ask it to expand on the second.
5. This is a debug build. Different runners may sign with different debug keys. A signature mismatch can require uninstalling the old debug app, which erases local data. Save important chats first.

## Browser-only development

Edit on the feature branch via GitHub or Codex. Changes under android/ or to the Android workflow automatically start a run. The workflow uses Java 17, Gradle 8.9 via setup-gradle, Android Gradle Plugin 8.7.3 and Kotlin 2.0.21. No local Android Studio, account secrets or API keys are needed for CI. Tests run before packaging. Each push consumes Actions resources. Older in-progress runs on the branch are cancelled. Manual dispatch in the GitHub UI may remain unavailable until the workflow exists on the default branch.

Equivalent cloud shell commands from android/ with those tools and the Android SDK available:

    gradle :app:testDebugUnitTest
    gradle :app:assembleDebug

## Connection and privacy

- Standard mode follows the main web client's messages contract. A request sends the current question and at most nine previous complete pairs from the open chat to the existing HTTPS Worker. Responses are plain text. No tool calls or returned commands are executed.
- **Settings → Authenticated mode** is for the jarvis-memory-auth-upgrade Worker only. Enable it only when that version is deployed. It sends login, history and chat actions and uses a bearer token kept in process memory. The Worker expects the original web Origin header. This compatibility header is not proof of identity. There is no automatic fallback on a failed login. The app starts in standard mode after process death.
- The Worker decides whether to use Gemini or Tavily. Actual model availability, search success, server retention and quotas depend on its deployment. The client cannot verify search execution from a text reply. A request stopped locally may still use server credits or update remote history.
- **Memory → Save local chats** is off by default. Enabling starts a new standard chat. Completed turns are saved using Room in app-private storage without additional database encryption. View and delete under Chats, or erase all in Memory. Turning saving off leaves previously saved chats intact. Avoid putting secrets in chats. Backups are disabled in the manifest.
- Authenticated history is held in memory on the device and stored by the upgrade Worker in a single shared server conversation. Device sign-out clears the local session. Server revocation and cloud edit/delete are unavailable. Do not use a shared Worker for multiple people's private history.
- Microphone permission is optional. The app requests it only from a mic or hands-free tap. Android recognition and synthesis providers can use their own networks. No raw audio is saved by JARVIS. No screen service or device control is registered.

## Voice on your phone

The cyan waveform icon identifies the new app. This debug build uses dev.jarvis.assistant.voice so Phase 1 can stay installed. Its local chats and preferences remain in the original app. Reinstallation of a differently signed Phase 2 build may lose local Phase 2 data.

1. Tap the cyan mic. Grant access while using the app. Speak, review the text and tap Send. Settings offers automatic sending and English (India) or Telugu input.
2. Use Read aloud for one reply, or Sound on for new replies. Settings offers three rates. Telugu script selects the Telugu voice. Install the appropriate language pack in your Android speech engine if needed. Mixed language pronunciation varies.
3. Hands-free requires a separate Start tap. It sends finalized phrases to the Worker and reads responses, even with automatic sending and spoken replies off. Recognition restarts after playback. Keep the app on Home. This is turn-based. Tap the mic to interrupt speech, or Stop to end. Say “stop listening” or “ఆపు” during a listening turn to finish without sending that phrase.
4. Pausing the activity or leaving Home shuts down voice and disables automatic playback for an outstanding request. Tap Stop to cancel a pending request locally. There is no wake word or background listening.

## Physical-device checks

Test denied permissions, microphone contention, Bluetooth, unsupported language packs, calls, interruption, silence, airplane mode, rotation and screen lock. Check that partial phrases never submit, that Stop prevents relistening and that the mic indicator clears. Audio level events depend on the recognizer. Test large fonts, keyboard resizing, long replies, local chat restoration and battery use on the Vivo. No provider credentials or microphone are used in the JVM tests.
