# Saathi Demo

Saathi opens inside a simulated Nexus 6P running Android 7.1.2. On your first visit, choose **English** or **हिन्दी**. Saathi remembers your choice. You can change it in the header. Tap the microphone and say “Find the stopwatch in Clock” or “घड़ी में स्टॉपवॉच ढूँढो।” To write your goal, choose **Type instead** and then **Start guide**. **Voice & privacy** contains the read-aloud preferences. Use Home to find the handshake shortcut or Overview to return to Saathi.

With the hands-free microphone enabled, Realtime listens during the guide, including while Saathi prepares or reads a step. It checks each utterance against the words Saathi is reading before interrupting. Spoken questions use the current screen and the same planner as typed questions. Say “Try a different route” or describe a new goal. Use **Change goal** to type it instead. Drag the card by its header, or focus **Move** and use the arrow keys. When the task is complete, Saathi asks if you need anything else. Say your next goal to continue, or say “No thanks” to end the conversation. You can also select **Done**. The microphone pauses on private screens and while the page is hidden. Use **Mic on · mute** to mute it yourself.

During a guide, Saathi can send a cropped image of the simulated phone alongside its visible control labels. The planner uses the image to distinguish controls by their position and grouping. Screenshot sharing starts enabled. Turn it off under **Voice & privacy** to use labels alone. Saathi excludes its guide overlay and skips images on private screens, in the notification shade and while entering text.

## Run from a clone

The [project README](../README.md) covers the one-command Docker launcher and native Android setup. To serve the browser demo directly with Git and Python 3.9 or newer, run these commands from this `demo/` directory.

```sh
python setup_demo.py
python site.py
```

Open [the local demo](http://127.0.0.1:5173/). Setup fetches Android Time Machine at `e20bcbf0b92398539e9e747e76bfea180bd39348` and applies the patches in `integration/`. They provide embedded startup, launcher registration, phone sizing and device keyboard input for Hindi. Repeating setup preserves the integration. The app, guide, screen reader, voice capture and API client live in `saathi/`. The simulator and its third-party assets carry the notices in its checkout. [Android Time Machine](https://github.com/szabolevi98/android-time-machine)

## Publish the frontend

Run `python setup_demo.py` followed by `python site.py --export`, then publish the generated `dist/` directory on a static HTTPS host. HTTPS or localhost is required for microphone access. The local server and exporter share the same public asset list. Repeating an export replaces the generated directory.

The frontend uses the public production guide service. Requests from hosted copies use the deployment owner's OpenAI account. No website key or local backend is needed. [Backend health](https://saathi-demo-api.vercel.app/health)

## Backend development

The maintainer's private `backend/` directory is ignored by Git and deployed as a separate Vercel project. Its ASGI entry point is `app:app`. Set `OPENAI_API_KEY` and a random `SAATHI_CONTINUATION_SECRET` of at least 32 bytes in that project's environment. Optional public documentation lookup uses Upstash Redis REST credentials (`KV_REST_API_URL` and `KV_REST_API_TOKEN`, or the corresponding `UPSTASH_REDIS_REST_*` variables). Signed lookup approvals expire after ten minutes. Redis stores guide and pass IDs for the per-guide allowance. If Redis is unavailable, guidance continues with the planned route.

With the private backend available, install its `requirements.txt` in a Python virtual environment and run `python -m uvicorn app:app --port 8765` from that directory. On the local demo origin, the following browser console command selects this backend. Reload the page after changing the setting.

```js
localStorage.setItem('saathi.localApi', 'http://127.0.0.1:8765')
```

Clear the override with `localStorage.removeItem('saathi.localApi')`. For a single visit, open [the local demo with the local API](http://127.0.0.1:5173/?apiPort=8765). The link selects the backend port for that tab.

To test the same local backend on a USB-connected Android phone, run `adb reverse tcp:8765 tcp:8765`. From the repository root on Windows, install the debug app with `.\gradlew.bat :app:installDebug -PsaathiLocalApiPort=8765`, then open Saathi. Keep the USB connection active while testing.

## Browser verification

With the demo server running, use `npm ci` and `npm run test:browser`. The tests use Microsoft Edge on Windows and Playwright Chromium elsewhere. Install Chromium with `npx playwright install chromium` on systems using that browser. Set `PLAYWRIGHT_CHANNEL` to choose another installed channel. The deterministic suites intercept model calls.

To exercise the deployed service, run `node tests/live-browser.cjs`. This incurs OpenAI usage. Set `SAATHI_MIC_WAV` to the absolute path of a mono WAV recording saying “Open Settings and find Display” to exercise the microphone flow.
