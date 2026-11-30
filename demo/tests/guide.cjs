// Run against the local Saathi Demo server. All model requests are intercepted.
const assert = require('node:assert/strict');
const {after, before, test} = require('node:test');
const {chromium} = require('playwright');

const site = process.env.SAATHI_TEST_URL || 'http://127.0.0.1:5173';
const mock = 'http://localhost:46666';
let browser;
before(async () => { browser = await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL || (process.platform === 'win32' ? 'msedge' : undefined)}); });
after(async () => { await browser?.close(); });

function routePlan() {
  return {route:{milestones:['Open the right app','Reach the requested screen'],success:'The target screen is visible',findings:[]}};
}
function instruction(screen, label) {
  const target = screen.controls.find(control=>control.label===label);
  if (!target) return {kind:'info',message:'Scroll to find '+label+'.'};
  return {kind:'highlight',targetId:target.id,gesture:'tap',message:'Tap '+label+'.'};
}
function navigationStep(screen) {
  const title = screen.headings[0];
  return instruction(screen, title==='Saathi' ? 'Home' : title==='Home launcher' ? 'Apps' : title==='Apps' ? 'Clock' : 'Stopwatch');
}
async function fixture(t, respond, {handsFree = false, intent = () => ({intent:'other',newGoal:null})} = {}) {
  const context = await browser.newContext();
  const page = await context.newPage();
  page.setDefaultTimeout(10000);
  const calls = [], errors = [];
  page.on('pageerror',e => errors.push(e.message));
  await page.addInitScript(base => {
    localStorage.setItem('saathi.localApi',base);
  },mock);
  await page.route('**/*',async route => {
    const url = new URL(route.request().url());
    if (url.origin === new URL(site).origin) return route.continue();
    if (url.origin !== mock) return route.abort();
    const body=url.pathname === '/voice-turn' ? route.request().postDataBuffer() : route.request().postDataJSON();
    calls.push({path:url.pathname,body});
    const result=url.pathname === '/guide-intent' ? await intent(body) : await respond(url.pathname,body,calls);
    try {
      if (Buffer.isBuffer(result)) await route.fulfill({contentType:'application/octet-stream',body:result});
      else await route.fulfill({status:result.status || 200,json:result});
    }
    catch (error) { if (!/closed|abort|cancel|invalid interception/i.test(error.message)) throw error; }
  });
  await page.goto(site);
  const frame=page.frameLocator('iframe');
  await frame.locator('[data-language=en]').click();
  await frame.locator('[data-saathi-start]').waitFor();
  const btn = name => frame.getByRole('button',{name,exact:true}).first();
  const message = text => frame.locator('.saathi-card').getByText(text,{exact:true}).waitFor();
  const start = async (goal, readAloud = false) => {
    assert.equal(calls.length,0,'Opening the demo must not call the model');
    await frame.locator('[data-pref=handsFree]').setChecked(handsFree);
    const options = frame.locator('[data-guide-options]');
    if (!(await options.evaluate(el => el.open))) await options.locator('summary').click();
    await frame.getByLabel('Read aloud with an AI-generated voice').setChecked(readAloud);
    await options.locator('summary').click();
    await frame.locator('[data-toggle-input]').click();
    await frame.getByLabel('Your goal').fill(goal);
    await btn('Agree and start guide').click();
  };
  t.after(async()=>{await context.close();assert.deepEqual(errors,[]);});
  return {page,frame,btn,message,start,calls};
}

test('visual guidance sends the simulated screen with private content and the guide removed', async t => {
  const f = await fixture(t,(path,body) => {
    if (path === '/plan') return body.phase === 'draft' ? {...routePlan(),researchPending:true,continuation:'test'} : routePlan();
    if (path === '/question') return {answer:'Use Home to reach the launcher.'};
    return navigationStep(body.screen);
  });
  const screen = f.frame.locator('#screen');
  await screen.evaluate(el => {
    const tile = document.createElement('div');
    tile.style.cssText = 'position:absolute;left:30%;top:40%;width:20%;height:15%;background:rgb(13,211,51);z-index:10000;pointer-events:none';
    tile.innerHTML = '<i data-sensitive style="position:absolute;inset:0;background:red"></i><i data-saathi-overlay style="position:absolute;inset:0;background:blue"></i>';
    el.append(tile);
  });
  await f.start('Find Clock');
  await f.message('Tap Home.');
  await f.btn('More').click(); await f.btn('Ask').click();
  await f.frame.getByLabel('Your question').fill('Why Home?');
  await f.btn('Send').click();
  await f.message('Use Home to reach the launcher.');
  for (const call of f.calls) {
    if (call.body.phase === 'research' || !['/plan','/step','/question'].includes(call.path)) {
      assert.equal(call.body.screenshot,undefined);
      continue;
    }
    assert.ok(call.body.screenshot,call.path + ' is missing the screenshot');
    const pixel = await screen.evaluate(async (el,jpeg) => {
      const img = new Image();
      img.src = 'data:image/jpeg;base64,' + jpeg;
      await img.decode();
      const canvas = document.createElement('canvas');
      canvas.width = img.width; canvas.height = img.height;
      const ctx = canvas.getContext('2d'); ctx.drawImage(img,0,0);
      const box = el.getBoundingClientRect();
      if (Math.abs(box.width / box.height - img.width / img.height) > .01) throw Error('Unexpected crop');
      // A badge should start at its control even when the phone is scaled or offset.
      const nav = el.querySelector('[data-key=home]').getBoundingClientRect();
      const badgeX = (nav.left - box.left + 2) * img.width / box.width;
      const badgeY = (nav.top - box.top + 2) * img.height / box.height;
      const [r,g,b] = ctx.getImageData(badgeX,badgeY,1,1).data;
      if (!(b > g+38 && r > g+15 && r < 150)) throw Error('Home badge is misaligned');
      return [...ctx.getImageData(img.width*.4,img.height*.475,1,1).data];
    }, call.body.screenshot);
    assert.ok(pixel[1] > 190 && pixel[0] < 30 && pixel[2] < 70, 'Expected exposed green screen tile, got '+pixel);
  }
});

test('a saved screenshot opt-out continues to use text guidance after reload', async t => {
  const f = await fixture(t,(path,body) => path === '/plan' ? routePlan() : navigationStep(body.screen));
  const options = f.frame.locator('[data-guide-options] summary');
  await options.click();
  const sharing = f.frame.getByLabel('Share simulated phone screenshots');
  assert.equal(await sharing.isChecked(),true);
  await sharing.uncheck();
  await f.page.reload();
  await options.click();
  assert.equal(await sharing.isChecked(),false);
  await f.start('Find Clock');
  await f.message('Tap Home.');
  assert.ok(f.calls.every(call => !('screenshot' in call.body)));
});

test('navigation during capture discards the old image and render failure falls back to labels', async t => {
  const f = await fixture(t,(path,body) => path === '/plan' ? routePlan() : instruction(body.screen,'Apps'));
  const screen = f.frame.locator('#screen');
  await screen.evaluate(async el => {
    await import('/saathi/vendor/html2canvas-1.4.1.min.js');
    window.html2canvas = async () => {
      if (el.dataset.captureStarted) throw Error('Renderer unavailable');
      el.dataset.captureStarted = 'yes';
      return new Promise(resolve => { window.releaseCapture = () => resolve(document.createElement('canvas')); });
    };
  });
  await f.start('Find Clock');
  await f.frame.locator('[data-capture-started=yes]').waitFor();
  await f.btn('Home').click();
  await screen.evaluate(() => window.releaseCapture());
  await f.message('Tap Apps.');
  assert.ok(f.calls.some(call => call.path === '/step'));
  for (const {body} of f.calls) {
    assert.equal(body.screen.headings[0],'Home launcher');
    assert.equal(body.screenshot,undefined);
  }
});

test('instructions and spotlight appear when cloud audio starts; dismissed audio cannot reveal them', async t => {
  let release, requested;
  let pending = new Promise(resolve => { requested = resolve; });
  const f = await fixture(t, async (path, body) => {
    if (path === '/plan') return routePlan();
    if (path === '/speech') {
      const hold = new Promise(resolve => { release = resolve; });
      requested();
      await hold;
      return Buffer.alloc(4800);
    }
    return navigationStep(body.screen);
  });
  const layer = f.frame.locator('.saathi-layer');
  await layer.evaluate(layer => {
    const start = AudioBufferSourceNode.prototype.start;
    AudioBufferSourceNode.prototype.start = function(...args) {
      start.apply(this, args);
      queueMicrotask(() => {
        layer.dataset.atPlayback = layer.querySelector('[role=status]').textContent;
        layer.dataset.lit = String(!layer.querySelector('.saathi-outline').hidden);
      });
    };
  });
  await f.start('Find Clock', true);
  await pending;
  const loader = f.frame.locator('.saathi-loader');
  assert.equal(await loader.isVisible(), true);
  assert.equal(await loader.evaluate(el => {
    const ring = el.getBoundingClientRect(), screen = el.parentElement.getBoundingClientRect();
    return Math.abs(ring.x + ring.width / 2 - screen.x - screen.width / 2) < 2 &&
      Math.abs(ring.y + ring.height / 2 - screen.y - screen.height / 2) < 2 &&
      getComputedStyle(el).pointerEvents === 'none';
  }), true);
  assert.equal(await f.frame.getByText('Tap Home.',{exact:true}).count(),0);
  assert.equal(await f.frame.locator('.saathi-outline').isVisible(),false);
  release();
  await f.message('Tap Home.');
  assert.equal(await loader.isVisible(), false);
  assert.equal(await layer.getAttribute('data-at-playback'),'Tap Home.');
  assert.equal(await layer.getAttribute('data-lit'),'true');
  assert.equal(await f.btn('Ask').isVisible(),false);
  assert.deepEqual(await layer.getByRole('button').allTextContents(), ['More','Stop']);
  const outline = f.frame.locator('.saathi-outline');
  assert.match(await outline.evaluate(el => getComputedStyle(el).boxShadow),/rgba\(0, 0, 0, 0\.1\d*\)/);
  pending = new Promise(resolve => { requested = resolve; });
  await f.btn('Home').click();
  await pending;
  await f.btn('Stop').click();
  release();
  assert.equal(await layer.isVisible(),false);
});

test('gesture cards stay beside tap and swipe targets in the embedded and expanded phone', async t => {
  const f = await fixture(t,(path, body) => {
    if (path === '/plan') return routePlan();
    if (body.screen.headings[0] === 'Apps') {
      assert.ok(body.screen.scrollGestures.includes('swipe_up'));
      return {kind:'scroll',gesture:'swipe_up',message:'Swipe up to see more apps.'};
    }
    return navigationStep(body.screen);
  });
  const layer = f.frame.locator('.saathi-layer');
  async function layout() {
    return layer.evaluate(el => {
      const box = el.getBoundingClientRect(), card = el.querySelector('.saathi-card').getBoundingClientRect();
      const target = el.querySelector('.saathi-outline').getBoundingClientRect();
      const side = el.dataset.side, gap = parseFloat(getComputedStyle(el).columnGap);
      const distance = {above:target.top - card.bottom,below:card.top - target.bottom,
        left:target.left - card.right,right:card.left - target.right}[side];
      const hit = document.elementFromPoint(target.x + target.width / 2,target.y + target.height / 2);
      return {side, adjacent:Math.abs(distance - gap) < 1.5,
        inside:card.left >= box.left && card.right <= box.right && card.top >= box.top && card.bottom <= box.bottom,
        accessible:!!hit && !hit.closest('[data-saathi-overlay]'), width:target.width,height:target.height,gap,
        animation:getComputedStyle(el.querySelector('.saathi-hand')).animationName};
    });
  }
  await f.start('Find more apps');
  await f.message('Tap Home.');
  assert.equal((await layout()).side,'above');
  await f.page.setViewportSize({width:390,height:844});
  await f.page.getByRole('button',{name:'Expand simulator'}).click();
  await f.page.waitForFunction(() => {
    const doc = document.querySelector('iframe').contentDocument;
    const outline = doc.querySelector('.saathi-outline').getBoundingClientRect();
    const home = doc.querySelector('#nav-bar [data-key=home]').getBoundingClientRect();
    return Math.abs(outline.top-home.top)<1 && Math.abs(outline.width-home.width)<1;
  });
  const tap = await layout();
  assert.ok(tap.inside && tap.adjacent && tap.accessible);
  assert.equal(tap.animation,'saathi-press');
  await f.btn('Home').click();
  await f.message('Tap Apps.');
  await f.btn('Apps').click();
  await f.message('Swipe up to see more apps.');
  const swipe = await layout();
  assert.ok(swipe.inside && swipe.adjacent && swipe.accessible);
  assert.ok(swipe.width <= swipe.gap*9+1 && swipe.height <= swipe.gap*6+1);
  assert.equal(swipe.animation,'saathi-trace');
  await f.page.emulateMedia({reducedMotion:'reduce'});
  assert.equal((await layout()).animation,'none');
  await f.btn('More').click(); await f.btn('Move').click();
  assert.equal(await layer.getAttribute('data-side'),null);
  const header = f.frame.locator('.saathi-card-head strong');
  const spot = await header.boundingBox();
  await f.page.mouse.move(spot.x+2,spot.y+2);
  await f.page.mouse.down();
  await f.page.mouse.move(spot.x+37,spot.y-38,{steps:8});
  await f.page.mouse.up();
  const pinned = f.frame.locator('.saathi-card.saathi-pinned');
  await pinned.waitFor();
  const before = await pinned.boundingBox();
  if (!(await f.btn('Move').isVisible())) await f.btn('More').click();
  await f.btn('Move').focus();
  await f.btn('Move').press('ArrowRight');
  const after = await pinned.boundingBox();
  assert.ok(after.x > before.x);
  await f.btn('Stop').click();
});

test('device narration reveals the step on speech start and missing voices fall back to text', async t => {
  const f = await fixture(t, (path, body) => path === '/plan' ? routePlan() : navigationStep(body.screen));
  const layer = f.frame.locator('.saathi-layer');
  await layer.evaluate(layer => {
    window.SpeechSynthesisUtterance = class {};
    Object.defineProperty(window, 'speechSynthesis', {value:{
      getVoices: () => [{localService:true, lang:'en-US'}],
      cancel() {},
      speak(utterance) {
        layer.dataset.queued = 'true';
        layer.startSpeech = () => { utterance.onstart(); utterance.onend(); };
      }
    }});
  });
  await f.frame.locator('[data-guide-options] summary').click();
  await f.frame.locator('[data-pref=deviceVoice]').check();
  await f.start('Find Clock', true);
  await f.frame.locator('.saathi-layer[data-queued]').waitFor();
  assert.equal(await f.frame.getByText('Tap Home.',{exact:true}).count(),0);
  await layer.evaluate(el => el.startSpeech());
  await f.message('Tap Home.');
  await layer.evaluate(() => { speechSynthesis.getVoices = () => []; });
  await f.btn('Home').click();
  await f.message('Tap Apps.');
  assert.ok(!f.calls.some(call => call.path === '/speech'));
});

test('the person operates the phone; follow-ups preserve the instruction and completion uses observed evidence',async t=>{
  const f=await fixture(t,(path,body)=>{
    if (path==='/plan') return routePlan();
    if (path==='/question') return {answer:'Clock contains the stopwatch.'};
    const active=body.screen.controls.find(c=>c.label==='Stopwatch' && c.states.includes('selected'));
    if (active) return {kind:'complete',message:'The stopwatch is open.',confirmed:['Reach the requested screen']};
    return navigationStep(body.screen);
  });
  await f.start('Find the stopwatch in Clock');
  await f.message('Tap Home.');
  await f.page.getByRole('button',{name:'Expand simulator'}).click();
  await f.message('Tap Home.');
  await f.page.getByRole('button',{name:'Exit full screen'}).click();
  await f.message('Tap Home.');
  assert.equal(f.calls.filter(call=>call.path==='/plan').length,1);
  await f.btn('More').click(); await f.btn('Ask').click();await f.frame.getByLabel('Your question').fill('Why Home?');
  await f.btn('Send').click();await f.message('Clock contains the stopwatch.');
  await f.btn('Back to step').click();
  for(const label of ['Home','Apps','Clock','Stopwatch']){
    await f.message('Tap '+label+'.');await f.btn(label).click();
  }
  await f.message('The stopwatch is open.');
  const final=f.calls.filter(c=>c.path==='/step').at(-1);
  assert.ok(final.body.screen.controls.some(c=>c.label==='Stopwatch' && c.states.includes('selected')));
  assert.ok(final.body.context.some(c=>c.includes('Observed tap on Stopwatch')));
  await f.btn('Done').click();assert.equal(await f.frame.locator('.saathi-layer').isVisible(),false);
});

test('a failed call retries; clarification, a detour and missing research continue from the actual screen',async t=>{
  let plans=0, research=0, attempts=0;
  const f=await fixture(t,(path,body)=>{
    if(path==='/plan'){
      if(body.phase==='research'){research++;return {status:409};}
      if(++plans===1)return {question:'Which settings screen would you like?'};
      assert.ok(body.context.some(c=>c.includes('/ User: Display')));
      // Returning via Home can trigger a new planning pass after the wrong turn.
      // Only the clarification pass in this fixture requests documentation.
      if (body.reason.startsWith('The route returned to a previously attempted action.')) return routePlan();
      return {...routePlan(),researchPending:true,continuation:'opaque'};
    }
    if(++attempts===1)return {status:503};
    const title=body.screen.headings[0];
    if(title==='Apps')return instruction(body.screen,'Settings');
    if(title==='Clock')return instruction(body.screen,'Home');
    if(title==='Settings') {
      if(body.screen.headings.includes('Display'))return {kind:'complete',message:'Display settings are open.',confirmed:['Reach the requested screen']};
      return instruction(body.screen,'Display');
    }
    return navigationStep(body.screen);
  });
  await f.start('Find my setting');await f.message('Which settings screen would you like?');
  await f.btn('Reply').click();await f.frame.getByLabel('Your reply').fill('Display');
  await f.btn('Send').click();await f.btn('Retry').click();
  for(const label of ['Home','Apps']){await f.message('Tap '+label+'.');await f.btn(label).click();}
  await f.frame.locator('.saathi-card').getByText(/^(?:Scroll to find|Tap) Settings\.$/).waitFor();
  await f.btn('Clock').click();await f.message('Tap Home.');
  await f.btn('Home').click();await f.btn('Apps').click();
  const settings=f.btn('Settings');
  await settings.scrollIntoViewIfNeeded();await settings.click();
  await f.frame.locator('.saathi-card').getByText(/^(?:Scroll to find|Tap) Display\.$/).waitFor();
  const display=f.frame.locator('.ngst-title').filter({hasText:/^Display$/});
  await display.scrollIntoViewIfNeeded();
  await f.message('Tap Display.');
  await display.click();await f.message('Display settings are open.');
  assert.equal(research,1);
});

test('navigation invalidates a delayed answer and stopping cancels a pending step',async t=>{
  let releaseQuestion, releaseStep, waiting=false;
  const questionPending=new Promise(resolve=>releaseQuestion=resolve);
  const stepPending=new Promise(resolve=>releaseStep=resolve);
  const f=await fixture(t,async(path,body)=>{
    if(path==='/plan')return routePlan();
    if(path==='/question'){await questionPending;return {answer:'Stale explanation'};}
    if(waiting){await stepPending;return {kind:'info',message:'Late instruction'};}
    return navigationStep(body.screen);
  });
  await f.start('Find the stopwatch');await f.message('Tap Home.');
  await f.btn('More').click(); await f.btn('Ask').click();await f.frame.getByLabel('Your question').fill('Why?');
  await f.btn('Send').click();await f.message('Thinking about your question…');
  await f.btn('Home').click();await f.message('Tap Apps.');releaseQuestion();
  assert.equal(await f.frame.getByText('Stale explanation').count(),0);
  waiting=true;await f.btn('Apps').click();await f.message('Reading this screen…');
  await f.btn('Stop').click();releaseStep();
  assert.equal(await f.frame.locator('.saathi-layer').isVisible(),false);
});

test('private handoff suppresses model calls until the user returns and resumes',async t=>{
  let handoff=false;
  const f=await fixture(t,(path,body)=>{
    if(path==='/plan')return routePlan();
    if(body.screen.headings[0]==='Clock' && !handoff){
      // A simulated server handoff to a visible local control; the same guard is used
      // for platform account pickers, without logging in or sending credentials.
      handoff=true;return {...instruction(body.screen,'Cities'),kind:'sign_in',message:'Continue privately.'};
    }
    return navigationStep(body.screen);
  });
  await f.start('Try a private handoff');
  for(const label of ['Home','Apps','Clock']){await f.message('Tap '+label+'.');await f.btn(label).click();}
  await f.btn('Resume').waitFor();
  const calls=f.calls.length;
  await f.btn('Home').click();await f.btn('Resume').click();
  await f.btn('Apps').click();await f.btn('More').click(); await f.btn('Move').click();await f.btn('Clock').click();
  assert.equal(f.calls.length,calls);
  await f.btn('Resume').click();await f.message('Tap Stopwatch.');
});

test('unsupported tasks stay informational and ungrounded completion requires confirmation',async t=>{
  let steps=0;
  const f=await fixture(t,(path,body)=>{
    if(path==='/plan')return routePlan();
    if(++steps===1)return {kind:'info',message:'This phone cannot place a real call.'};
    return {kind:'complete',message:'Unsupported completion',confirmed:[]};
  });
  await f.start('Make a real phone call');await f.message('This phone cannot place a real call.');
  await f.btn('More').click(); await f.btn('I’m stuck').click();await f.message('Have you reached your goal?');
  assert.equal(await f.frame.getByText('Unsupported completion').count(),0);
  await f.btn('Stop').click();
});

test('a yes reply to the deployed result prompt finishes without requesting another step', async t => {
  const prompt = 'Did you reach the result you wanted?';
  const f = await fixture(t, path => path === '/plan' ? routePlan() : {kind:'clarify',message:prompt});
  await f.start('Open my stopwatch');
  await f.message(prompt);
  const calls = f.calls.length;
  await f.btn('Reply').click();
  await f.frame.getByLabel('Your reply').fill('yes');
  await f.btn('Send').click();
  await f.message('You reached your goal.');
  await f.btn('Done').click();
  assert.equal(f.calls.length, calls);
});

test('only an affirmative answer to a final confirmation completes the guide', async t => {
  const prompts = ['Do you want to use Clock?', 'Is the task finished?', 'Have you found what you needed?'];
  let steps = 0;
  const f = await fixture(t, (path, body) => {
    if (path === '/plan') return routePlan();
    if (path === '/voice-turn') return {kind:'statement',text:'Yes, I did.'};
    return {kind:'clarify',message:prompts[steps++],confirmingCompletion:steps > 1};
  });
  await f.start('Open my stopwatch');
  for (const [index, reply] of ['yes', 'not yet'].entries()) {
    await f.message(prompts[index]);
    await f.btn('Reply').click();
    await f.frame.getByLabel('Your reply').fill(reply);
    await f.btn('Send').click();
  }
  await f.message(prompts[2]);
  // Supply one captured utterance, keeping the guide's real spoken-reply flow.
  await f.frame.locator('.saathi-card').evaluate(() => {
    window.SaathiVoice.record = () => ({result:Promise.resolve(new Uint8Array(6400)),cancel() {}});
  });
  await f.btn('More').click(); await f.btn('Speak').click();
  await f.message('You reached your goal.');
  await f.btn('Done').click();
  assert.equal(steps,3);
});

test('the post-typing satisfaction prompt is terminal even when the visitor navigates immediately',async t => {
  const prompt = 'Did the app show the result you expected? Reply yes or no.';
  const f = await fixture(t,path => path === '/plan' ? routePlan() : {kind:'clarify',message:prompt,replan:true});
  await f.start('Find my result');
  await f.message(prompt);
  await f.btn('Reply').click();
  await f.frame.getByLabel('Your reply').fill('Yes, I am satisfied with the result. Thank you!');
  await f.btn('Send').click();
  await f.message('You reached your goal.');
  const before = f.calls.length;
  await f.btn('Home').click();
  await f.page.waitForTimeout(550);
  await f.message('You reached your goal.');
  assert.equal(f.calls.length,before);
});

test('closing audio survives a screen change while synthesis is pending', async t => {
  const prompt = 'Can I help with anything else?';
  let release;
  const f = await fixture(t,async (path,body) => {
    if (path === '/plan') return routePlan();
    if (path === '/speech') {
      if (body.text.includes(prompt)) await new Promise(resolve => { release = resolve; });
      return Buffer.alloc(4800,20);
    }
    return {kind:'complete',message:'Clock is open.',confirmed:['Reach the requested screen']};
  });
  const pending = f.page.waitForRequest(req=>req.url()===mock+'/speech' && req.postDataJSON().text.includes(prompt));
  await f.start('Find Clock',true);
  await pending;
  await f.btn('Home').click();
  release();
  await f.message('Clock is open.');
  await f.message(prompt);
  assert.equal(f.calls.filter(call=>call.path==='/step').length,1);
  await f.btn('Done').click();
});

test('a typed change of goal replaces the previous route while narration is pending',async t => {
  let release;
  const f = await fixture(t,async (path,body) => {
    if (path === '/plan') return routePlan();
    if (path === '/speech') {
      if (body.text === 'Original instruction.') await new Promise(resolve => { release = resolve; });
      return Buffer.alloc(4800);
    }
    return {kind:'info',message:body.goal === 'First goal' ? 'Original instruction.' : 'New instruction.'};
  });
  const initialAudio = f.page.waitForRequest(req=>req.url()===mock+'/speech');
  await f.start('First goal',true);
  await initialAudio;
  await f.btn('More').click(); await f.btn('Change goal').click();
  await f.frame.getByLabel('New goal').fill('New goal');
  await f.btn('Send').click();
  await f.message('New instruction.');
  release();
  assert.equal(await f.frame.getByText('Original instruction.',{exact:true}).count(),0);
  assert.deepEqual(f.calls.filter(c=>c.path==='/plan').map(c=>c.body.goal),['First goal','New goal']);
});

test('hands-free completion speaks, accepts another goal and listens until the visitor declines',async t => {
  let release;
  const turns = ['Actually show me Clock instead','Continue in Clock','What does Clock do?',
    'That was all I was looking for','Yes please','Find the alarm','That worked','No, thank you'];
  const f = await fixture(t,async (path,body) => {
    if (path === '/realtime-call') return phone.evaluate(require('./realtime-peer.cjs'),body.sdp);
    if (path === '/plan' && body.goal === 'Old goal') await new Promise(resolve => { release = resolve; });
    if (path === '/plan') return routePlan();
    if (path === '/question') {
      assert.ok(body.screenshot);
      return {answer:'Clock has alarms and a stopwatch.'};
    }
    if (path === '/speech') return Buffer.alloc(48000 * 5,20);
    return {kind:'info',message:body.goal === 'Find the alarm' ? 'Open Alarm.' : 'Continue in Clock.'};
  },{handsFree:true,intent:body=>body.text.startsWith('Actually') ? {intent:'redirect',newGoal:'Find Clock'} :
    {intent:body.text.startsWith('What') ? 'other' : 'satisfied',newGoal:null}});
  const phone = f.page.frames().find(frame => frame.url().includes('/7.1.2/'));
  const layer = f.frame.locator('.saathi-layer');
  await layer.evaluate((el,turns)=>{
    el.transcripts = turns;
    navigator.mediaDevices.getUserMedia = async () => {
      const dest = new AudioContext().createMediaStreamDestination();
      el.tracks = dest.stream.getTracks();
      return dest.stream;
    };
    const stop = AudioBufferSourceNode.prototype.stop;
    AudioBufferSourceNode.prototype.stop = function(...args) { el.stops = (el.stops || 0)+1; return stop.apply(this,args); };
  },turns);
  const planning = f.page.waitForRequest(req=>req.url()===mock+'/plan');
  await f.start('Old goal',true);
  await f.frame.locator('[data-guide=mic][aria-pressed=true]').waitFor({state:'attached'});
  await planning;
  await layer.evaluate(el=>el.utterance());
  await f.message('Continue in Clock.');
  release();
  const plans=f.calls.filter(call=>call.path==='/plan').map(call=>call.body.goal);
  assert.deepEqual(plans,['Old goal','Find Clock']);
  await f.frame.locator('[data-guide=mic][aria-pressed=true]').waitFor({state:'attached'});
  await layer.evaluate(el=>el.utterance());
  await f.page.waitForTimeout(350);
  assert.equal(await layer.evaluate(el=>el.stops || 0),0,'echo stopped narration');
  assert.equal(f.calls.filter(call=>call.path==='/guide-intent').length,1,'echo caused analysis');
  await f.message('Continue in Clock.');
  await layer.evaluate(el=>el.utterance());
  await f.message('Clock has alarms and a stopwatch.');
  assert.ok(await layer.evaluate(el=>el.stops > 0),'human speech should interrupt narration');
  await layer.evaluate(el=>el.utterance());
  await f.message('You reached your goal.');
  await f.message('Can I help with anything else?');
  assert.ok(f.calls.some(c=>c.path==='/speech' && c.body.text==='You reached your goal. Can I help with anything else?'));
  assert.ok(await layer.evaluate(el=>el.tracks.length===1 && el.tracks[0].readyState==='live'));
  await layer.evaluate(el=>el.utterance());
  await f.message('What would you like help with?');
  await layer.evaluate(el=>el.utterance());
  await f.message('Open Alarm.');
  await layer.evaluate(el=>el.utterance());
  await f.message('Can I help with anything else?');
  await layer.evaluate(el=>el.utterance());
  await layer.waitFor({state:'hidden'});
  assert.ok(await layer.evaluate(el=>el.tracks.every(track=>track.readyState==='ended')));
  assert.deepEqual(f.calls.filter(c=>c.path==='/plan').map(c=>c.body.goal),['Old goal','Find Clock','Find the alarm']);
  assert.equal(f.calls.filter(call=>call.path==='/realtime-call').length,1);
});
