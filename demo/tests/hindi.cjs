const assert = require('node:assert/strict');
const {after, before, test} = require('node:test');
const {chromium} = require('playwright');

const base = process.env.SAATHI_TEST_URL || 'http://127.0.0.1:5173';
const mock = 'http://localhost:46666';
const goal = 'घड़ी में स्टॉपवॉच ढूँढो';
const line = 'नीचे Home बटन पर टैप करें।';
const testSpeech = Buffer.alloc(4800);
for (let i = 0; i < testSpeech.length / 2; i++) {
  testSpeech.writeInt16LE(Math.round(4000 * Math.sin(2 * Math.PI * 220 * i / 24000)), i * 2);
}
let browser;

before(async () => {
  browser = await chromium.launch({
    channel:process.env.PLAYWRIGHT_CHANNEL || (process.platform === 'win32' ? 'msedge' : undefined),
    args:['--use-fake-ui-for-media-stream','--use-fake-device-for-media-stream']
  });
});
after(() => browser?.close());

async function openHindi(t, respond) {
  const context = await browser.newContext({permissions:['microphone']});
  t.after(() => context.close());
  await context.addInitScript(origin => localStorage.setItem('saathi.localApi', origin), mock);
  const page = await context.newPage();
  page.setDefaultTimeout(9000);
  const calls = [];
  await page.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url());
    if (url.origin === new URL(base).origin) return route.continue();
    if (url.origin !== mock) return route.abort();
    const path = url.pathname;
    const data = path === '/voice-turn' ? request.postDataBuffer() : request.postDataJSON();
    calls.push({path, data, query:url.searchParams.toString()});
    if (path === '/speech') return route.fulfill({contentType:'application/octet-stream',body:testSpeech});
    const result = path === '/guide-intent' ? {intent:'other',newGoal:null} : await respond(path,data);
    return route.fulfill({json:result});
  });
  await page.goto(base);
  const frame = page.frameLocator('iframe');
  await frame.locator('[data-language=hi]').click();
  await frame.locator('[data-start-voice]').waitFor();
  await frame.locator('[data-pref=handsFree]').uncheck();
  assert.equal(await frame.getByLabel('आपका लक्ष्य').getAttribute('lang'),'hi');
  assert.equal(calls.length,0);
  return {page, frame, calls, card:frame.locator('.saathi-card')};
}

function draft() {
  return {route:{milestones:['स्टॉपवॉच खोलें'],success:'स्टॉपवॉच दिख रही है।',findings:[]}};
}
function home(data) {
  const target = data.screen.controls.find(control=>control.label==='Home');
  assert.ok(target, 'Keep the actual simulator button label as grounding evidence');
  return {kind:'highlight',targetId:target.id,gesture:'tap',message:line};
}

for (const mode of ['automatic','device without Hindi','manual']) {
  test('Hindi narration plays in the simulator: ' + mode, async t => {
    const f = await openHindi(t,(path,data) => path === '/plan' ? draft() : home(data));
    const layer = f.frame.locator('.saathi-layer');
    await layer.evaluate(el => {
      Object.defineProperty(window,'speechSynthesis',{value:{
        getVoices:() => [{localService:true,lang:'en-US'}],cancel() {}
      }});
      let duringSubmit = false;
      document.addEventListener('submit', () => {
        duringSubmit = true;
        setTimeout(() => { duringSubmit = false; },0);
      },true);
      const context = window.AudioContext;
      window.AudioContext = class extends context {
        constructor(...args) {
          super(...args);
          this.createdDuringSubmit = duringSubmit;
        }
      };
      const original = AudioBufferSourceNode.prototype.start;
      AudioBufferSourceNode.prototype.start = function(...args) {
        const result = original.apply(this,args);
        if (this.context.state === 'running' && this.buffer?.getChannelData(0).some(n => Math.abs(n) > 0.01)) {
          el.dataset.hindiPlayback = this.context.createdDuringSubmit ? 'from-submit' : 'from-listen';
        }
        return result;
      };
    });
    if (mode !== 'automatic') {
      await f.frame.locator('[data-guide-options] summary').click();
      if (mode === 'manual') await f.frame.locator('[data-pref=readAloud]').uncheck();
      else await f.frame.locator('[data-pref=deviceVoice]').check();
    }
    await f.frame.locator('[data-toggle-input]').click();
    await f.frame.locator('#saathi-goal').fill(goal);
    await f.frame.locator('[data-saathi-start] button[type=submit]').click();
    await f.card.getByText(line).waitFor();
    if (mode !== 'automatic') {
      assert.ok(!f.calls.some(call => call.path === '/speech'));
      if (mode === 'manual') await f.card.getByRole('button',{name:'और',exact:true}).click();
      const name = mode === 'manual' ? 'सुनें' : 'एआई की आवाज़ इस्तेमाल करें';
      await f.card.getByRole('button',{name,exact:true}).click();
    }
    await f.frame.locator('[data-hindi-playback]').waitFor({state:'attached'});
    assert.equal(await layer.getAttribute('data-hindi-playback'),mode === 'automatic' ? 'from-submit' : 'from-listen');
    assert.deepEqual(f.calls.map(call => call.path),['/plan','/step','/speech']);
    assert.deepEqual(f.calls.at(-1).data,{text:line,language:'hi'});
  });
}

test('changing languages keeps the draft and a denied microphone leaves Hindi typing available', async t => {
  const f = await openHindi(t, () => { throw Error('Unexpected model request'); });
  const field = f.frame.locator('#saathi-goal');
  await f.frame.locator('[data-toggle-input]').click();
  await field.fill(goal);
  for (const language of ['en','hi']) {
    await f.frame.locator('[data-change-language]').click();
    await f.frame.locator('[data-language='+language+']').click();
    assert.equal(await field.inputValue(), goal);
  }
  await field.evaluate(() => {
    navigator.mediaDevices.getUserMedia = async () => { throw new DOMException('Denied','NotAllowedError'); };
  });
  await f.frame.locator('[data-toggle-input]').click();
  await f.frame.locator('[data-start-voice]').click();
  await f.frame.locator('.saathi-error').getByText(/माइक्रोफ़ोन की अनुमति नहीं मिली/).waitFor();
  assert.equal(await field.inputValue(), goal);
  assert.equal(await f.frame.locator('[data-saathi-start] button[type=submit]').isEnabled(),true);
  assert.equal(f.calls.length,0);
});

test('Hindi typed guidance, follow-ups, clarification, negative and affirmative answers', async t => {
  let steps = 0;
  const f = await openHindi(t,(path,data) => {
    if (path === '/plan') return draft();
    if (path === '/question') return {answer:'Home से आप फ़ोन की मुख्य स्क्रीन पर जाएँगे।'};
    if (++steps===1) return home(data);
    return {kind:'clarify',message:'क्या आपका काम हो गया?',confirmingCompletion:true};
  });
  const control = name => f.card.getByRole('button',{name,exact:true});
  await f.frame.locator('[data-guide-options] summary').click();
  await f.frame.locator('[data-pref=readAloud]').uncheck();
  await f.frame.locator('[data-toggle-input]').click();
  await f.frame.getByLabel('आपका लक्ष्य').fill(goal);
  await f.frame.locator('[data-saathi-start] button[type=submit]').click();
  await f.card.getByText(line).waitFor();
  assert.equal(await f.card.locator('.saathi-cue').innerText(),'टैप करें');
  await control('और').click(); await control('सवाल पूछें').click();
  await f.card.getByLabel('आपका सवाल').fill('Home बटन क्या करता है?');
  await control('भेजें').click();
  await f.card.getByText('Home से आप फ़ोन की मुख्य स्क्रीन पर जाएँगे।').waitFor();
  await control('चरण पर लौटें').click();
  await f.frame.getByRole('button',{name:'Home',exact:true}).click();
  await f.card.getByText('क्या आपका काम हो गया?').waitFor();
  for (const reply of ['नहीं, अभी नहीं।','हाँ, हो गया।']) {
    await control('जवाब दें').click();
    await f.card.getByLabel('आपका जवाब').fill(reply);
    await control('भेजें').click();
    if (reply.startsWith('नहीं')) await f.card.getByText('क्या आपका काम हो गया?').waitFor();
  }
  await f.card.getByText('आपका काम हो गया।').waitFor();
  assert.ok(f.calls.some(call=>call.data.context?.some(entry=>entry.includes('नहीं, अभी नहीं।'))));
  assert.ok(f.calls.every(call=>call.data.language==='hi' && call.data.goal===goal));
  const more = 'क्या मैं किसी और काम में आपकी मदद करूँ?';
  await f.card.getByText(more,{exact:true}).waitFor();
  const closingSpeech = f.page.waitForRequest(req => new URL(req.url()).pathname === '/speech');
  await control('और').click(); await control('सुनें').click();
  assert.deepEqual((await closingSpeech).postDataJSON(),{language:'hi',text:'आपका काम हो गया। '+more});
  await control('जवाब दें').click();
  await f.card.getByLabel('आपका जवाब').fill('नहीं, धन्यवाद।');
  await control('भेजें').click();
  await f.card.waitFor({state:'hidden'});
  await f.page.reload();
  await f.frame.locator('[data-start-voice]').waitFor();
  assert.equal(await f.frame.locator('[data-saathi-app]').getAttribute('lang'),'hi');
});

test('Hindi speech goal, narration, spoken follow-up and verified stop', async t => {
  let heard = 0;
  const f = await openHindi(t,(path,data) => {
    if (path==='/voice-turn') return [{kind:'statement',text:goal},{kind:'question',text:'यह बटन क्या करता है?'},{kind:'statement',text:'गाइड रोकें।'}][heard++];
    if (path==='/plan') return draft();
    if (path==='/step') return home(data);
    if (path === '/question') {
      assert.ok(data.screenshot);
      return {answer:'यह मुख्य स्क्रीन का बटन है।'};
    }
    assert.equal(path,'/guide-voice');
    return {kind:'command',text:'गाइड रोकें।',command:'stop'};
  });
  async function utterance(button) {
    await button.click();
    const finish = f.card.getByRole('button',{name:'बोलना पूरा हुआ'});
    await finish.waitFor();
    // Chromium's fake microphone emits periodic voiced tones.
    await f.page.waitForTimeout(1150);
    if (await finish.isVisible()) {
      const mainMic = f.frame.locator('[data-start-voice].listening');
      if (await mainMic.isVisible()) await mainMic.click();
      else await finish.click();
    }
  }
  await utterance(f.frame.locator('[data-start-voice]'));
  await f.card.getByText(line).waitFor();
  await f.card.getByRole('button',{name:'और',exact:true}).click();
  await utterance(f.card.getByRole('button',{name:'बोलें',exact:true}));
  await f.card.getByText('यह मुख्य स्क्रीन का बटन है।').waitFor();
  await f.card.getByRole('button',{name:'और',exact:true}).click();
  await utterance(f.card.getByRole('button',{name:'बोलें',exact:true}));
  await f.card.waitFor({state:'hidden'});
  const spoken = f.calls.find(call=>call.path==='/voice-turn');
  assert.equal(spoken.query,'language=hi');
  assert.ok(spoken.data.length>=6400);
  assert.ok(f.calls.filter(call=>call.path==='/speech').some(call=>call.data.text===line));
  for (const call of f.calls.filter(call=>call.path!=='/voice-turn')) {
    assert.equal((call.data.step || call.data).language,'hi');
  }
  assert.equal(f.calls.filter(call=>call.path==='/question').length,1);
  assert.equal(f.calls.filter(call=>call.path==='/guide-voice').length,1);
});
