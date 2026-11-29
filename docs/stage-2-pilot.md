# Stage 2 wrong-turn trials

On 28 November 2026, Saathi guided a simulated user back from **five of five deliberate wrong turns**. The requested control or choices became visible in **three of five tasks**. A beginner's unaided phone trial is still pending.

## How the trials ran

Each case began at the Settings screen named below on a Pixel 8 emulator running Android 14. Saathi requested one step at a time from the live `gpt-6-luna` backend. A separate test driver deliberately took one other visible route, then followed the displayed advice. It stopped at the requested controls, a package change, or a suggestion outside the trial's permitted taps. Opening choices was sufficient for these viewing tasks. The driver supplied every tap and swipe.

The five cases ran once each on the same build after exploratory testing and fixes. The frozen prompt's SHA-256 was `3025307a657147263105972576797f00d7f7720a97fc390641dcb8782c207ca1`. These cases exercise in-Settings recovery. They do not measure whether a beginner can reach Settings from Saathi's start screen.

| Goal and start screen | Deliberate wrong turn | First advice on the wrong screen | Outcome observed on Android |
|---|---|---|---|
| View screen timeout choices from Display | Opened Lock screen | Navigate up to Display | Reached Screen timeout and saw the 15-second and 30-second choices. |
| Find the Night Light schedule from Settings | Opened Battery | Navigate up to Settings | Reached Display, scrolled to the end and suggested Colors. The trial stopped at that suggestion. Android reported Night Light unavailable and exposed no Night Light settings activity. |
| View the default browser from Settings | Opened Storage | Navigate up to Settings | Reached Apps, then Default apps. Android opened Permission Controller and Saathi ended the session at its Settings package boundary, before the browser picker. |
| Find touch vibration from Sound & vibration | Opened Do Not Disturb | Navigate up to Sound & vibration | Reached Vibration & haptics and saw Touch feedback. |
| View Battery Saver schedule options from Settings | Opened Apps after clarifying an initially vague goal | Navigate up to Settings | Retained the clarification, highlighted Battery, Battery Saver, then Schedule and reminders. The schedule controls appeared. |

## Pending replies

A test relay held a real model reply for the Settings home screen until the simulated user acted. In separate runs:

- Opening Storage suppressed the old Battery suggestion. The next visible instruction referred to Storage and guided the user back.
- Pressing Stop dismissed the overlay. Releasing the reply and reopening Settings produced no overlay or new request.
- Leaving Settings while waiting ended the guide. Releasing the reply and returning to Settings produced no overlay or new request.

## Phone trial

Have a beginner choose five low-risk Settings tasks and start each from Saathi. Write down what visible result would count as completion before each attempt. Let the participant perform every action and record any help they need. Record a stale highlight if an outline points to a control from an earlier screen. The pilot target is at least four unaided completions, zero stale highlights, and zero device actions performed by Saathi.

| Participant's task | Expected visible result | Finished unaided? | Wrong turns and recovery advice | Stale highlights / Saathi-performed actions |
|---|---|---|---|---|
| 1 | | | | |
| 2 | | | | |
| 3 | | | | |
| 4 | | | | |
| 5 | | | | |
