# Saathi

Saathi helps people find their way around an Android phone, one tap at a time. Someone who wants to time a walk can ask “Find the stopwatch in Clock” in English or “घड़ी में स्टॉपवॉच ढूँढो” in Hindi. Saathi highlights the next control, shows how to tap or swipe, and can read the instruction aloud. The person holding the phone makes each choice.

**[Try the live Saathi demo on Vercel](https://saathi-demo-five.vercel.app/)**

[Read the pitch deck (PDF)](output/pdf/Saathi-Pitch-Deck.pdf) for the audience, architecture, estimated model cost per user and proposed launch plan.

## Who it helps

- **For someone new to smartphones**, a spoken or typed goal is enough to start. They can describe what they want in everyday language, follow the highlight and practice the action themselves.
- **For an older adult who finds a busy screen or a long set of instructions hard to follow**, Saathi gives one instruction at a time. They can replay it, read the card, or move it aside to see the screen underneath.
- **When someone takes a different turn**, the guide looks at the screen they reached. They can ask a question or choose **I’m stuck** without starting the task over.

## Try the browser demo with Docker

With Docker Engine running and Docker Compose installed, run this command from the repository root.

```sh
docker compose up --build
```

Open [Saathi at localhost:3000](http://localhost:3000/). Choose **English** or **हिन्दी** inside the simulated phone. Select **Type instead**, enter the stopwatch goal above, and choose **Start guide**. Follow the highlighted controls yourself. You can also use the microphone if you grant browser permission.

**Compose launches only the browser demo.** It serves a simulated Nexus 6P running Android 7.1.2 in your browser. The first build downloads the pinned simulator and applies Saathi’s integration patches. After the build, the main screen opens without an API key or a `.env` file. Live guidance and cloud voice use the hosted Saathi service and require internet access. The native app runs separately on a phone or Android emulator.

Press Ctrl+C to stop the demo and run `docker compose down` to remove the container. If port 3000 is occupied, copy `.env.example` to `.env` at the repository root and change `SAATHI_DEMO_PORT`. Open localhost on the port you chose. For setup without Docker and browser tests, see the [demo README](demo/README.md).

## Run the Android app

1. Install JDK 17 and Android SDK Platform 36. In Android Studio, open this repository’s root directory (the one containing `settings.gradle.kts`), select JDK 17 for Gradle and let the project sync.
2. Start an Android 11 or newer emulator in Device Manager, or connect an Android 11+ phone with USB debugging enabled and accept the debugging prompt. When using the command line, `adb devices` should list the target as `device`.
3. Select the **app** run configuration and your device in Android Studio, then click **Run**. To install from the repository root with the Gradle wrapper instead, use the command for your platform.

   | Platform | Install the debug app |
   | --- | --- |
   | Windows PowerShell | `.\gradlew.bat :app:installDebug` |
   | macOS or Linux | `sh ./gradlew :app:installDebug` |

4. Open **Saathi** on the device, choose your language, and enable **Saathi guidance** in Android’s Accessibility settings. Return to Saathi. Choose **Type instead** or grant microphone permission and speak your goal. The device needs internet access for live guidance. The hosted service supplies the API credentials.

## Architecture

| Component | Responsibility |
| --- | --- |
| `app/` · Kotlin and Jetpack Compose | Presents onboarding and voice controls. An Android accessibility service reads the active window, assigns temporary IDs to visible controls, and verifies the target before drawing a touch-through highlight. |
| `guide/` · Kotlin | Holds the guidance rules for interpreting a suggested step, tracking progress and handling follow-up replies or interruptions. Its JVM tests exercise those rules independently of a device. |
| `demo/` · JavaScript, HTML and CSS | Runs Saathi inside the Android Time Machine browser simulator. Its screen reader gets labels and positions from the simulated phone’s web page. The Docker image serves the exported site with Nginx. |
| Hosted Saathi API · FastAPI on Vercel | Both clients send the goal and current screen context over HTTPS. The service calls OpenAI to plan a route and select the next step. For hands-free voice, it negotiates a WebRTC connection and the client exchanges audio directly with OpenAI. |

For the stopwatch example, the planner can propose a route through Clock. On each new screen the client sends the available controls. The service suggests a target, the client checks that it is still present, and the user taps it. If a different screen opens, the next step uses that screen.

**Screen sharing and privacy.** Saathi omits editable field values from the labels it sends and pauses on recognized private screens. Screenshot sharing starts enabled in the demo and on supported Android devices (Android 14+). It can be switched off in **Voice & privacy**. Visible titles, labels and images may contain personal information.

## Speaking and asking questions

With hands-free listening enabled and microphone permission granted, you can interrupt an instruction, ask a question, or change the goal by speaking. Vercel negotiates a WebRTC call with GPT-Realtime-2.1 mini. During the call the microphone streams directly to OpenAI, which detects speech and turn endings. The same connection carries spoken guide instructions back to the phone. Open **More** on the guide card to mute or unmute the microphone, repeat an instruction, ask a question or change your goal. A private handoff or unreadable screen pauses capture. Stopping the guide or locking the device ends the microphone session. You can also type or use the single-turn microphone.

Saathi shows each instruction alongside the highlighted control as narration starts. Drag the card to reposition it. **Voice & privacy** lets you turn narration off or use an installed device voice in your selected language. GPT-Realtime-2.1 mini generates cloud narration in English and Hindi. If narration is unavailable, the instruction remains readable.

Answer a clarification, ask about the step, or give a different goal at any time during guidance. When you confirm success, Saathi asks whether it can help with anything else. Say your next goal to continue from the current screen, or say “No, thank you” to finish.

## How a step works

Before the first instruction, the planner drafts a short route and describes how to recognize success. An ambiguous goal gets a clarifying question. Each step then uses the current screen to select one action. A user can take a different route and continue from the screen they actually reach.

The planner decides whether public documentation would resolve a specific gap. A separate check reviews the proposed product and feature phrase before it goes to web search. Only the phrase goes to the search-enabled call. Saathi keeps the resulting findings with the route and links their sources on instructions that use them. Each planning pass allows one search, with two searches across the guide including recovery. An unavailable lookup falls back to the tentative route. For an approved lookup, the app sends the backend’s signed continuation with the draft route. The hosted backend enforces the guide’s search allowance across instances.

Tap **I’m stuck** to ask for a revised route. Saathi can also replan after observing two attempts at the same action without progress, detecting a repeated route, or failing to ground the next action. An ordinary wrong turn uses current-screen guidance. If replanning meets the same obstacle again, Saathi asks what happened. A private handoff waits for the user's return.

For an ordinary form, Android reports the field label or hint and whether it has focus. The guide skips field values and editable descendants. A focused field offers **Finished typing** when Saathi is waiting for entry. Changed results can also trigger the next instruction. Saathi uses accessibility descriptions, linked labels, and selected or expanded states when the app exposes them. The instruction panel uses the visible keyboard bounds to leave room for input.

The current guide keeps its goal, route, and confirmed milestones through the session, alongside six recent context entries. When a clarification is active, its question and answer take one of those slots. Suggestions are marked unconfirmed. A matched tap or **Finished typing** contributes separate evidence of what the user did. Ending the session clears this history on the phone.

When a task requires signing in, the model can mark a visible sign-in button for a private handoff. Saathi pauses screen observations as soon as it highlights that button. Choose your account and finish signing in yourself. The **Move** button repositions the paused guide if it covers a control. Return to the original app and tap **Resume** to continue your goal from the screen you reached. You can also cancel sign-in and resume there.

On navigation screens, Android reports available system gesture areas, Quick Settings footer controls and visible launcher shortcuts. Saathi matches shortcut labels against installed launcher activities locally. The request excludes the installed app inventory, notification shade messages, and tile values.

For each settled app screen, Android sends the goal, recent guidance, the latest clarification, visible headings and labeled controls with temporary IDs to the hosted Saathi service. The server calls the OpenAI Responses API with structured output and `store=False`. Neither the server nor client writes conversation content to disk. OpenAI account data controls apply to API processing. Screen titles and control labels can contain personal information. The pilot omits summary fields and editable values. Android checks for private screen titles, headings, password fields and sensitive accessibility nodes locally before preparing a request. These checks depend on the information the device provides.

On a recognized private screen, Saathi clears its highlight, keeps your goal and pauses screen reading. Finish the step yourself, leave the private screen and tap **Done**. Saathi checks the foreground screen locally when you tap. If it is still private or unavailable, the guide stays paused. Use **More → Move** to reposition the panel or **Stop** to end the session.

The model can suggest a highlight or scroll, ask a question, offer information, or indicate completion. The Kotlin client rechecks the active window, current controls and bounds before drawing. On Android 14 and later, **Voice & privacy → Share app screenshots with Luna** also sends the current app window for planning, step selection and follow-up explanations. Sharing is on by default. You can turn it off in Voice & privacy, and Saathi remembers your choice. Saathi masks recognized input fields, excludes its overlay and uses labels alone when capture is unavailable. Images may contain visible personal details. Apps and manufacturers expose different labels, and an unexposed control cannot be highlighted. The pilot supports the default display and guidance in English and Hindi. Android's reduced-motion setting turns the animated hand into a still illustration.

## Verify

```powershell
.\gradlew.bat :guide:jvmTest :app:assembleDebug
```

The [spoken follow-up benchmark](docs/spoken-followups.md) records latency and cost for two voice paths.

For a pilot trial, choose five low-risk tasks after freezing the prompt. Record the start screen, whether each suggestion helped, and whether the user finished unaided. Also try a wrong turn, an ambiguous request, switching apps during a pending response, and stopping while waiting. Check that the outline clears on an unreadable screen and guidance resumes on a readable app. Confirm the animated hand stays in its card and the highlight lets the user's tap through. The pilot target is four of five tasks completed with zero stale highlights or assistant-performed device actions.

The [Stage 2 pilot report](docs/stage-2-pilot.md) records the earlier Settings-only build's five wrong-turn trials, three pending-reply checks, and a scorecard for the physical-phone trial.
