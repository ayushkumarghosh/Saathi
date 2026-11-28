# Saathi · Android Settings pilot

Type a goal in English, open the system Settings app yourself, and follow one suggestion at a time. Saathi reads accessibility labels and control types. A tap-through outline marks the current suggestion. Only the user navigates, taps, scrolls, and changes settings.

## Run locally

Requires JDK 17, Android SDK platform 36, Python 3.12+, and an Android 11+ device or emulator with USB debugging. Run these commands from this project in PowerShell.

1. Set `OPENAI_API_KEY` in a local `.env` at the project root or in the server process environment. Optionally set `SAATHI_MODEL` to another Responses API model supporting structured output. The default is `gpt-5.4-mini`.
2. Start the pilot server in its own terminal.

   ```powershell
   py -3.12 -m venv .venv
   .\.venv\Scripts\python -m pip install -r server/requirements.txt
   .\.venv\Scripts\python -m uvicorn server.main:app --host 127.0.0.1 --port 8765 --no-access-log
   ```

3. Connect one pilot device and install the app.

   ```powershell
   adb reverse tcp:8765 tcp:8765
   .\gradlew.bat :app:installDebug
   ```

4. Open Saathi. Tap **Open Accessibility settings**, enable **Saathi guidance**, and return. Enter a goal and select **Agree and start guide**. Open the main Settings screen within one minute. Answer a clarification in the guide panel, use **Retry** if the server is unavailable, or select **Stop** at any time. Leaving Settings ends an active guide.

The pilot server is local and unauthenticated. The USB/emulator reverse tunnel keeps it on loopback. Reconnect the tunnel after unplugging the phone. Once testing is finished, stop the server, disable Saathi guidance, and run `adb reverse --remove tcp:8765`.

## How a step works

Android identifies the system Settings package at runtime. For each settled screen, it sends the typed goal, recent suggestions and replies, visible headings, and labeled controls with temporary IDs to FastAPI. The server calls the OpenAI Responses API with structured output and `store=False`. Neither the server nor client writes conversation content to disk. OpenAI account data controls apply to API processing. Some Settings labels may contain personal information. The pilot omits summary fields and editable values and stops on recognized private pages, password fields, and exposed sensitive nodes. These checks depend on the information the device provides.

The model can suggest a highlight or scroll, ask a question, offer information, or indicate completion. The Kotlin client rechecks the active window, current controls and bounds before drawing. Coordinates and screenshots stay off the network. Different manufacturers expose different labels, and an unexposed control cannot be highlighted. The current pilot supports the default display and English Settings. It requires an online server for suggestions.

## Verify

```powershell
.\gradlew.bat :guide:jvmTest :app:assembleDebug
.\.venv\Scripts\python -m unittest server.test_main
```

For a pilot trial, choose five low-risk tasks after freezing the prompt. Record the start screen, whether each suggestion helped, and whether the user finished unaided. Also try a wrong turn, an ambiguous request, moving to another screen during a pending response, leaving Settings, and stopping while waiting. Check that a visible outline tracks its control, clears on an unknown screen, and lets the user's tap through. The pilot target is four of five tasks completed with zero stale highlights or assistant-performed device actions.
