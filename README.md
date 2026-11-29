# Saathi · Android guidance pilot

Type an Android task in English, such as “Find the stopwatch in Clock.” Saathi guides you from its own screen through the launcher and into apps or Settings. It suggests one step based on the current accessibility tree. A touch-through outline marks where to act. The instruction card beside it demonstrates taps and swipes. Only the user navigates, taps, scrolls, and makes changes.

## Run locally

Requires JDK 17, Android SDK platform 36, Python 3.12+, and an Android 11+ device or emulator with USB debugging. Run these commands from this project in PowerShell.

1. Set `OPENAI_API_KEY` in a local `.env` at the project root or in the server process environment. Optionally set `SAATHI_MODEL` to another Responses API model supporting structured output. The default is `gpt-6-luna`.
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

4. Open Saathi. Tap **Open Accessibility settings**, enable **Saathi guidance**, and return. Enter a goal and select **Agree and start guide**. Follow the suggestion and wait for fresh advice as the screen changes. Answer a clarification in the guide panel, use **Retry** if the server is unavailable, or select **Stop** at any time. An active guide follows you when you switch apps.

The pilot server is local and unauthenticated. The USB/emulator reverse tunnel keeps it on loopback. Reconnect the tunnel after unplugging the phone. Once testing is finished, stop the server, disable Saathi guidance, and run `adb reverse --remove tcp:8765`.

## How a step works

For an ordinary form, Android reports the field label or hint and whether it has focus. The guide skips field values and editable descendants. A focused field offers **Finished typing** when Saathi is waiting for entry. Changed results can also trigger the next instruction. Saathi uses accessibility descriptions, linked labels, and selected or expanded states when the app exposes them. The instruction panel uses the visible keyboard bounds to leave room for input.

The current guide keeps the original goal and up to six recent context entries in memory. When a clarification is active, its question and answer take one of those slots. Suggestions are marked unconfirmed. A matched tap or **Finished typing** contributes separate evidence of what the user did. Ending the session clears this history.

When a task requires signing in, the model can mark a visible sign-in button for a private handoff. Saathi pauses screen observations as soon as it highlights that button. Choose your account and finish signing in yourself. The **Move** button repositions the paused guide if it covers a control. Return to the original app and tap **Resume** to continue your goal from the screen you reached. You can also cancel sign-in and resume there.

On navigation screens, Android reports available system gesture areas, Quick Settings footer controls and visible launcher shortcuts. Saathi matches shortcut labels against installed launcher activities locally. The request excludes the installed app inventory, notification shade messages, and tile values.

For each settled app screen, Android sends the goal, recent guidance, the latest clarification, visible headings and labeled controls with temporary IDs to FastAPI. The server calls the OpenAI Responses API with structured output and `store=False`. Neither the server nor client writes conversation content to disk. OpenAI account data controls apply to API processing. Screen titles and control labels can contain personal information. The pilot omits summary fields and editable values. Android checks for private screen titles, headings, password fields and sensitive accessibility nodes locally before preparing a request. These checks depend on the information the device provides.

On a recognized private screen, Saathi clears its highlight, keeps your goal and pauses screen reading. Finish the step yourself, leave the private screen and tap **Done**. Saathi checks the foreground screen locally when you tap. If it is still private or unavailable, the guide stays paused. Use **Move** to reposition the panel or **Stop** to end the session.

The model can suggest a highlight or scroll, ask a question, offer information, or indicate completion. The Kotlin client rechecks the active window, current controls and bounds before drawing. Coordinates and screenshots stay off the network. Apps and manufacturers expose different labels, and an unexposed control cannot be highlighted. The pilot supports the default display and English guidance. Android's reduced-motion setting turns the animated hand into a still illustration.

## Verify

```powershell
.\gradlew.bat :guide:jvmTest :app:assembleDebug
.\.venv\Scripts\python -m unittest server.test_main
```

To compare models with the production prompt on synthetic screens, run `.\.venv\Scripts\python -m server.evaluate_models`. This makes paid API calls and prints action/target matches, observed latency and estimated standard API cost.

For a pilot trial, choose five low-risk tasks after freezing the prompt. Record the start screen, whether each suggestion helped, and whether the user finished unaided. Also try a wrong turn, an ambiguous request, switching apps during a pending response, and stopping while waiting. Check that the outline clears on an unreadable screen and guidance resumes on a readable app. Confirm the animated hand stays in its card and the highlight lets the user's tap through. The pilot target is four of five tasks completed with zero stale highlights or assistant-performed device actions.

The [Stage 2 pilot report](docs/stage-2-pilot.md) records the earlier Settings-only build's five wrong-turn trials, three pending-reply checks, and a scorecard for the physical-phone trial.
