# JARVIS for Android · Phase 1

This is a native Kotlin app for Android 8.0+ (API 26), compiled and targeted at API 35. It lives alongside the independent web application. No web or Worker deployment is required to compile the app. The Vivo T4x 5G is within the OS target range, with device verification pending.

## Get the APK from your phone

1. Sign into GitHub in your browser. Open [JARVIS builds](https://github.com/darlaniteesh86-debug/KAI-AI-Assistant/actions?query=branch%3Afeature%2Fjarvis-android-phase1). Choose the latest successful **JARVIS Android** run on the Phase 1 branch.
2. Under **Artifacts**, download **JARVIS-debug** within seven days. Extract the ZIP using Files and open **app-debug.apk**.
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
- Only Internet permission is requested. The orb waveform is decorative. Microphone, background listening, accessibility access, routines and device control are unavailable. Future capability interfaces have no executors registered.

## Device checklist

- Check startup, navigation, dark theme contrast, large fonts, keyboard resizing, scrolling and rotation. Compare idle power usage with Reduce motion on and off.
- Verify cancellation on slow mobile data, airplane-mode recovery and long replies. Test sign-in only against a compatible Worker.
- Confirm opted-in chats survive a restart and that deletion persists. Check local and authenticated conversations stay separate.
- Verify no microphone, notification or accessibility prompts. Phase 2 should add opt-in foreground recognition, clean interruptible speech and physical-device tests before any hands-free claims.
