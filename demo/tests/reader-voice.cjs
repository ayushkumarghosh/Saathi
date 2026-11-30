// Run with the demo server running and the project's Playwright installed.
const assert = require('node:assert/strict');
const {chromium} = require('playwright');

(async () => {
  const browser = await chromium.launch({
    channel:process.env.PLAYWRIGHT_CHANNEL || (process.platform === 'win32' ? 'msedge' : undefined),
    args:['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream']
  });
  try {
    const tab = await browser.newPage({viewport:{width:1200, height:950}});
    const errors = [];
    tab.on('pageerror', e => errors.push(e.message));
    await tab.addInitScript(() => {
      localStorage.setItem('saathi.localApi','http://localhost:46666');
      document.addEventListener('DOMContentLoaded', () => {
        window.NG?.register('saathi-test-probe', {init(c) { window.testContext = c; }});
      }, {capture:true});
    });
    const site = process.env.SAATHI_TEST_URL || process.env.BASE || 'http://127.0.0.1:5173';
    await tab.goto(site);
    const phone = () => tab.frames().find(frame => frame.url().includes('versions/7.1.2/'));
    let page = phone();
    await page.waitForFunction(() => window.testContext);
    await page.waitForFunction(() => window.SaathiReader && window.SaathiVoice);
    const snapshot = () => page.evaluate(() => {
      const seen = SaathiReader.read(testContext);
      return {private:seen.private, screen:seen.screen};
    });
    // Exercise native Chromium IME composition/commit in the real goal field.
    // Simulated Gboard would set inputmode=none and hide mobile input methods.
    await page.locator('[data-language=hi]').click();
    await page.locator('[data-toggle-input]').click();
    const goal = page.locator('#saathi-goal');
    await goal.focus();
    assert.equal(await goal.evaluate(el=>el.matches(':lang(hi)') && el.inputMode !== 'none'),true);
    assert.equal(await page.locator('.ngboard').count(),0);
    const ime = await tab.context().newCDPSession(tab);
    const devanagari = 'घड़ी';
    await ime.send('Input.imeSetComposition',{text:devanagari,selectionStart:devanagari.length,selectionEnd:devanagari.length});
    await ime.send('Input.insertText',{text:devanagari});
    await tab.keyboard.insertText(' में स्टॉपवॉच');
    assert.equal(await goal.inputValue(),'घड़ी में स्टॉपवॉच');
    await ime.detach();
    await page.locator('[data-change-language]').click();
    await page.locator('[data-language=en]').click();
    await goal.focus();
    await page.locator('.ngboard').waitFor();
    await page.locator('[data-key=back]').click();
    await page.getByRole('button',{name:'Home',exact:true}).click();
    await page.getByRole('button',{name:'Apps',exact:true}).waitFor();
    const home = await snapshot();
    assert.ok(home.screen.controls.some(c => c.label === 'Apps'));
    assert.ok(home.screen.controls.some(c => c.label === 'Home'));
    assert.ok(home.screen.scrollGestures.includes('swipe_right'));
    assert.deepEqual(home.screen.headings, ['Home launcher']);
    await page.getByRole('button',{name:'Apps',exact:true}).click();
    const clock = page.getByRole('button',{name:'Clock',exact:true}).first();
    await clock.waitFor(); await clock.scrollIntoViewIfNeeded();
    await page.waitForFunction(() => SaathiReader.read(testContext).screen.controls.some(c => c.label === 'Clock'), null, {timeout:3500});
    await clock.click(); await page.getByRole('button',{name:'Stopwatch',exact:true}).click();
    assert.ok((await snapshot()).screen.controls.find(c => c.label === 'Stopwatch').states.includes('selected'));
    await page.getByRole('button',{name:'Home',exact:true}).click();
    await page.getByRole('button',{name:'Apps',exact:true}).click();
    await page.getByRole('button',{name:'Settings',exact:true}).first().click();
    const title = page.getByText('Display',{exact:true}).first();
    await title.scrollIntoViewIfNeeded();
    await page.waitForFunction(() => SaathiReader.read(testContext).screen.controls.some(c => c.label === 'Display'), null, {timeout:3500});
    await title.click(); await page.locator('.ngst-abtitle').filter({hasText:'Display'}).waitFor();
    assert.ok((await snapshot()).screen.headings.includes('Display'));

    const privacy = await page.evaluate(async () => {
      // Deliberately build editable, occluded and off-screen fixtures in the
      // actual nested viewport. Only names of visible, safe controls may leave.
      const c = testContext, root = c.el.viewport;
      const {capture} = await import('/saathi/screenshot.js');
      const image = () => capture(c,SaathiReader.read(c),new AbortController().signal);
      root.innerHTML = '<h2>Example</h2><h3>Results for NEVER_SEND_FIELD</h3><input id="plain" aria-label="NEVER_SEND_ARIA" placeholder="Name" value="NEVER_SEND_FIELD"><button aria-label="Look up NEVER_SEND_FIELD">Search again</button><button>Visible</button><button style="display:none">NEVER_SEND_HIDDEN</button><button style="position:absolute;top:120%">NEVER_SEND_BELOW</button><div data-saathi-overlay><button>NEVER_SEND_CARD</button></div>';
      root.querySelector('input').focus();
      const plain = SaathiReader.read(c);
      if (await image()) throw Error('Captured a screen with entered text.');
      root.querySelector('[data-saathi-overlay] button').focus();
      const overlayKey = SaathiReader.read(c).key;
      if (overlayKey !== plain.key) throw Error('Guide card focus changed the underlying screen.');
      root.insertAdjacentHTML('beforeend','<input type="password" value="NEVER_SEND_SECRET">');
      const sensitive = SaathiReader.read(c);
      if (await image()) throw Error('Captured a credential screen.');
      root.querySelector('[type=password]').remove();
      c.ui.overlay='shade';
      c.el.overlay.innerHTML = '<div class="ngsh" style="background:white;position:absolute;inset:0"><button aria-label="NEVER_SEND_NOTIFICATION">NEVER_SEND_NOTIFICATION</button><button aria-label="NEVER_SEND_ACCOUNT" class="ngqs-user"></button><button data-action="ngqs-settings">NEVER_SEND_TILE_VALUE</button></div>';
      if (await image()) throw Error('Captured the notification shade.');
      return {plain:plain.screen, sensitive:sensitive.private, shade:SaathiReader.read(c).screen};
    });
    assert.equal(privacy.sensitive,true);
    assert.ok(privacy.plain.controls.some(c => c.label === 'Name' && c.role === 'TextField'));
    assert.ok(privacy.shade.controls.some(c => c.label === 'Settings'));
    assert.doesNotMatch(JSON.stringify(privacy), /NEVER_SEND/);

    const playback = await page.evaluate(async () => {
      const calls = [], spoken = [], requests = [];
      let voices = [{lang:'en-US',localService:true},{lang:'hi-IN',localService:false},{lang:'hi-IN',localService:true}];
      const originalFetch = window.fetch;
      const events = new EventTarget();
      Object.defineProperty(window, 'speechSynthesis', {configurable:true, value:{
        getVoices:() => voices, cancel:()=>{},
        addEventListener:events.addEventListener.bind(events),removeEventListener:events.removeEventListener.bind(events),
        speak:utterance=>{spoken.push([utterance.text,utterance.lang,utterance.voice.localService]); queueMicrotask(()=>utterance.onend());}
      }});
      window.SpeechSynthesisUtterance = class { constructor(text) { this.text = text; } };
      try {
        window.fetch = async (...args) => { calls.push(args[0]); requests.push(args[1].body); return new Response('',{status:502}); };
        await SaathiVoice.narrate('Private handoff',{privateStep:true});
        await SaathiVoice.narrate('On-device preference',{device:true});
        await SaathiVoice.narrate('Service unavailable');
        await SaathiVoice.narrate('डिस्प्ले खोलें',{language:'hi'});
        await SaathiVoice.narrate('सेटिंग खोलें',{language:'hi',privateStep:true});
        voices = voices.filter(v => v.lang !== 'hi-IN' || !v.localService);
        let textOnly = false;
        await SaathiVoice.narrate('यहाँ हिंदी आवाज़ नहीं है',{language:'hi',device:true,onStart:()=>{textOnly=true;}});
        voices=[];
        const loading = SaathiVoice.narrate('आवाज़ तैयार है',{language:'hi',device:true});
        voices=[{lang:'hi-IN',localService:true}]; events.dispatchEvent(new Event('voiceschanged'));
        await loading;
        let fresh = true;
        window.fetch = async () => { fresh = false; return new Response(new Uint8Array(4800)); };
        await SaathiVoice.narrate('Obsolete instruction',{current:()=>fresh});
        const ctrl = new AbortController();
        window.fetch = (_, opts) => new Promise((resolve,reject) => opts.signal.addEventListener('abort', ()=>reject(opts.signal.reason)));
        const pending = SaathiVoice.narrate('Stop during speech request',{signal:ctrl.signal}).catch(e=>e.name);
        ctrl.abort();
        return {spoken,calls,requests,textOnly,cancelled:await pending};
      } finally { window.fetch = originalFetch; SaathiVoice.clear(); }
    });
    assert.equal(playback.calls.length,2);
    assert.deepEqual(playback.requests.map(s=>JSON.parse(s)),[{text:'Service unavailable',language:'en'},{text:'डिस्प्ले खोलें',language:'hi'}]);
    assert.deepEqual(playback.spoken,[['Private handoff','en-US',true],['On-device preference','en-US',true],['Service unavailable','en-US',true],
      ['डिस्प्ले खोलें','hi-IN',true],['सेटिंग खोलें','hi-IN',true],['आवाज़ तैयार है','hi-IN',true]]);
    assert.equal(playback.textOnly,true);
    assert.equal(playback.cancelled,'AbortError');

    const voice = await page.evaluate(async () => {
      const states=[];
      const turn = SaathiVoice.record({onState:s=>states.push(s)});
      const timer = setTimeout(()=>turn.finish(), 1800);
      let audio;
      try {audio = await turn.result;} finally {clearTimeout(timer);}
      const pending = SaathiVoice.record();
      pending.cancel();
      const cancelled = await pending.result.catch(e => e.name);
      const original = navigator.mediaDevices.getUserMedia;
      navigator.mediaDevices.getUserMedia = async () => {throw new DOMException('Microphone denied','NotAllowedError');};
      let denied;
      try {denied = await SaathiVoice.record().result.catch(e=>e.name);}
      finally {navigator.mediaDevices.getUserMedia = original;}
      return {states,size:audio.length,cancelled,denied,stuck:SaathiVoice.command('Saathi, please I’m stuck.'),question:SaathiVoice.command('What does stop do?')};
    });
    assert.ok(voice.size>=6400 && voice.size<=960000 && !(voice.size%2));
    assert.deepEqual(voice.states,['requesting','recording','finished']);
    assert.equal(voice.cancelled,'AbortError'); assert.equal(voice.denied,'NotAllowedError');
    assert.equal(voice.stuck,'stuck'); assert.equal(voice.question,null);

    const speech = await page.evaluate(async () => {
      const original = window.fetch, requests = [];
      const pcm = new Uint8Array([1,0,2,0]);
      let reply = {kind:'statement',text:'घड़ी खोलें'};
      try {
        window.fetch = async (url,opts) => {
          const path = new URL(url);
          requests.push([path.pathname+path.search,typeof opts.body === 'string' ? JSON.parse(opts.body) : [...opts.body]]);
          return Response.json(reply);
        };
        const goal = await SaathiVoice.goal(pcm,undefined,'hi');
        await SaathiVoice.goal(pcm);
        const step = {language:'hi',goal:goal.text};
        reply = {kind:'command',text:'साथी, कृपया दोहराएँ।',command:'repeat'};
        const repeat = await SaathiVoice.followup(pcm,step,true);
        reply = {kind:'command',text:'गाइड बंद मत करो।',command:'stop'};
        const negated = await SaathiVoice.followup(pcm,step,false);
        reply = {kind:'command',text:'गाइड रोकें',command:'resume'};
        const mismatch = await SaathiVoice.followup(pcm,step,false);
        const match = text=>SaathiVoice.command(text,'hi');
        return {requests,goal:goal.text,repeat:repeat.command,negated:negated.command,mismatch:mismatch.command,
          parsed:['मैं अटक गई हूँ।','चरण पर वापस जाएँ॥','गाइड बंद करें।','क्या मैं गाइड रोकूँ?','तुमने कहा था गाइड बंद करो'].map(match)};
      } finally { window.fetch=original; }
    });
    assert.deepEqual(speech.requests.slice(0,2),[['/voice-turn?language=hi',[1,0,2,0]],['/voice-turn',[1,0,2,0]]]);
    assert.deepEqual(speech.requests[2],['/guide-voice',{step:{language:'hi',goal:'घड़ी खोलें'},speak:true,audio:'AQACAA=='}]);
    assert.equal(speech.repeat,'repeat'); assert.equal(speech.negated,null); assert.equal(speech.mismatch,null);
    assert.deepEqual(speech.parsed,['stuck','resume','stop',null,null]);

    // Real guide session inside the landing-page phone, backed by deterministic
    // native-schema responses. Wait through the privacy pause and explicit Done.
    const calls = [];
    await tab.route(/\/(plan|step)$/, async route => {
      const body = route.request().postDataJSON();
      calls.push(body);
      const reply = route.request().url().endsWith('/plan') ?
        {route:{milestones:['Open Settings'], success:'Settings is visible.', findings:[]}} :
        {kind:'info', targetId:null, gesture:null, message:'Explore the current screen.'};
      await route.fulfill({json:reply, headers:{'access-control-allow-origin':'*'}});
    });
    await tab.reload();
    page = phone();
    await page.waitForFunction(() => window.testContext);
    await tab.route('**/realtime-call', async route => {
      const answer = await page.evaluate(require('./realtime-peer.cjs'),route.request().postDataJSON().sdp);
      await route.fulfill({json:answer});
    });
    await page.locator('[data-toggle-input]').click();
    await page.locator('#saathi-goal').fill('Open Settings');
    await page.locator('[data-pref=handsFree]').uncheck();
    await page.locator('[data-guide-options] summary').click();
    await page.locator('[data-pref=readAloud]').uncheck();
    await page.getByRole('button',{name:'Agree and start guide'}).click();
    const card = page.locator('.saathi-card');
    await card.getByText('Explore the current screen.').waitFor();
    // Navigate to the simulator's own Wi-Fi page, using the same settings
    // navigation API its dashboard uses. No fabricated password field here.
    await page.evaluate(() => {
      testContext.open('settings');
      NG.settingsGo(testContext, 'wifi', 'Wi-Fi');
    });
    await card.getByText(/paused for privacy/i).waitFor();
    const countAtPause = calls.length;
    await card.getByRole('button',{name:'Done',exact:true}).click();
    await card.getByText(/still paused/i).waitFor();
    assert.equal(calls.length,countAtPause);
    await page.getByRole('button',{name:'Home',exact:true}).click();
    await card.getByRole('button',{name:'Done',exact:true}).click();
    await card.getByText('Explore the current screen.').waitFor();
    assert.ok(calls.length > countAtPause);
    assert.doesNotMatch(JSON.stringify(calls), /wi-fi|NEVER_SEND/i);
    await card.getByRole('button',{name:'More',exact:true}).click();
    await card.getByRole('button',{name:'Ask',exact:true}).click();
    await card.getByLabel('Your question').fill('That worked.');
    await card.getByRole('button',{name:'Send',exact:true}).click();
    await card.getByText('Can I help with anything else?').waitFor();
    const afterGoal = calls.length;
    await page.evaluate(() => {
      navigator.mediaDevices.getUserMedia = async () => {
        const stream = new AudioContext().createMediaStreamDestination().stream;
        window.followupTrack = stream.getAudioTracks()[0];
        return stream;
      };
    });
    await card.getByRole('button',{name:'More',exact:true}).click();
    await card.getByRole('button',{name:'Turn mic on',exact:true}).click();
    await card.locator('[data-guide=mic][aria-pressed=true]').waitFor({state:'attached'});
    await page.evaluate(() => {
      testContext.open('settings');
      NG.settingsGo(testContext,'wifi','Wi-Fi');
    });
    await card.getByText(/paused for privacy/i).waitFor();
    assert.equal(await page.evaluate(()=>followupTrack.readyState),'ended');
    await page.getByRole('button',{name:'Home',exact:true}).click();
    await card.getByRole('button',{name:'Done',exact:true}).click();
    await card.getByText('Can I help with anything else?').waitFor();
    await card.locator('[data-guide=mic][aria-pressed=true]').waitFor({state:'attached'});
    assert.equal(calls.length,afterGoal);
    await card.getByRole('button',{name:'Done',exact:true}).click();
    assert.deepEqual(errors,[]);

    const mobile = await browser.newContext({viewport:{width:390,height:844},deviceScaleFactor:2,isMobile:true,hasTouch:true});
    try {
      const touch = await mobile.newPage();
      await touch.goto(site);
      const phone = touch.frameLocator('iframe');
      await phone.locator('[data-language=hi]').tap();
      await phone.locator('[data-toggle-input]').tap();
      const editor = phone.locator('#saathi-goal');
      await editor.tap();
      assert.equal(await editor.evaluate(el=>el === document.activeElement && el.inputMode !== 'none'),true);
      assert.equal(await phone.locator('.ngboard').count(),0);
      // This leaves the host clipboard untouched and exercises the browser's
      // default text insertion path following an uncancelled paste.
      assert.equal(await editor.evaluate(el=>{
        const data=new DataTransfer(); data.setData('text/plain','Clock में घड़ी');
        return el.dispatchEvent(new ClipboardEvent('paste',{bubbles:true,cancelable:true,clipboardData:data}));
      }),true);
      await touch.keyboard.insertText('Clock में घड़ी');
      assert.equal(await editor.inputValue(),'Clock में घड़ी');
      assert.equal(await phone.locator('[data-saathi-start] button[type=submit]').isEnabled(),true);
    } finally { await mobile.close(); }
    console.log('PASS launcher, Clock, Settings, privacy, English and Hindi voice payloads/verified commands, narration fallback, microphone cancellation and denial, IME composition and mobile Hindi entry.');
  } finally { await browser.close(); }
})().catch(e=>{console.error(e);process.exitCode=1;});
