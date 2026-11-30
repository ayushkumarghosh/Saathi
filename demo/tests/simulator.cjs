const assert = require('node:assert/strict');
const { chromium } = require('playwright');

const address = process.env.DEMO_URL || 'http://127.0.0.1:5173/';
const channel = process.env.PLAYWRIGHT_CHANNEL || (process.platform === 'win32' ? 'msedge' : undefined);

async function navigate(page, frame) {
  await frame.getByRole('heading',{name:'Choose your language'}).waitFor();
  assert.equal(await frame.locator('[data-start-voice]').count(),0);
  await frame.locator('[data-language=en]').click();
  assert.equal(await frame.locator('#saathi-goal').isVisible(),false);
  await frame.locator('[data-change-language]').click();
  await frame.getByRole('heading',{name:'Choose your language'}).waitFor();
  await frame.locator('.ngnb-key[data-key=back]').click();
  await frame.locator('[data-start-voice]').waitFor();
  await frame.locator('[data-toggle-input]').click();
  assert.equal(await frame.locator('[data-start-voice]').isVisible(),false);
  const goal = frame.locator('.view-saathi #viewport').getByLabel('Your goal');
  await goal.waitFor();
  await goal.fill('Keep my draft');
  await frame.locator('#screen.ngboard-open').waitFor();
  // Hold past Gboard's blur timeout, as with a deliberate mouse or touch press.
  await frame.locator('.ngnb-key[data-key=back]').click({delay:180});
  await frame.locator('#screen.ngboard-open').waitFor({state:'hidden'});
  assert.equal(await goal.inputValue(), 'Keep my draft');
  if (await page.evaluate(() => navigator.maxTouchPoints > 0)) {
    await goal.tap();
    await frame.locator('#screen.ngboard-open').waitFor();
    await frame.locator('.ngnb-key[data-key=back]').tap();
    await frame.locator('#screen.ngboard-open').waitFor({state:'hidden'});
    assert.equal(await goal.inputValue(), 'Keep my draft');
  }
  await frame.locator('.ngnb-key[data-key=back]').click();
  await goal.waitFor({state:'hidden'});
  const shortcut = frame.locator('#viewport [data-app="saathi"]');
  assert.equal(await shortcut.count(), 1);
  await shortcut.click();
  await goal.waitFor();
  await frame.getByRole('button', {name: 'Overview', exact: true}).click();
  const task = frame.locator('[data-task="saathi"]');
  await task.waitFor();
  await task.locator('.ngrc-label').click();
  await goal.waitFor();
  await frame.getByRole('button', {name: 'Back', exact: true}).click();
  await goal.waitFor({state:'hidden'});
  await frame.getByRole('button', {name: 'Home', exact: true}).click();
  await frame.getByRole('button', {name: 'Apps', exact: true}).click();
  await frame.locator('.ngd-app[data-app="saathi"]').last().click();
  await goal.fill('Draft stays while expanding');
  await page.getByRole('button', {name: 'Explore the simulator'}).click();
  assert.equal(await goal.inputValue(), 'Draft stays while expanding');
  await page.getByRole('button', {name: 'Exit full screen'}).click();
  await page.reload();
  await page.frameLocator('iframe').locator('[data-start-voice]').waitFor();
  assert.equal(await frame.locator('[data-language=en]').count(),0);
}

async function unlock(page, frame) {
  const lock = frame.locator('.view-lock #viewport .nglk');
  await lock.waitFor();
  assert.equal(await frame.locator('[data-saathi-app]').count(), 0);
  const box = await lock.boundingBox();
  const x = box.x + box.width / 2;
  await page.mouse.move(x, box.y + box.height * .75);
  await page.mouse.down();
  await page.mouse.move(x, box.y + box.height * .32, {steps: 12});
  await page.mouse.up();
  for (const digit of '2468') await frame.locator('[data-action="ngbo-digit"][data-d="' + digit + '"]').click();
  await frame.locator('[data-action="ngbo-enter"]').click();
  await frame.locator('.view-saathi #viewport [data-saathi-app]').waitFor();
}

async function migratedLayout(browser) {
  const page = await browser.newPage({viewport: {width: 1280, height: 800}});
  const first = Array.from({length: 25}, (_, i) => ({
    type: 'app', app: i === 24 ? 'calendar' : 'clock', x: i % 5, y: Math.floor(i / 5)
  }));
  const second = [{type:'app', app:'settings', x:0, y:0}];
  const oldStore = 'android-time-machine-ng-v1';
  const original = {
    home: {pages:[first, second], hotseat:[null,null,'allapps',null,null]},
    settings:{lock:{type:'pin',secret:'2468'}}, clockWidget:true
  };
  await page.addInitScript(({oldStore, original}) => {
    if (window === window.top && !localStorage.getItem(oldStore)) {
      localStorage.setItem(oldStore, JSON.stringify(original));
    }
  }, {oldStore, original});
  try {
    await page.goto(address);
    for (let load = 0; load < 2; load++) {
      const frame = page.frameLocator('iframe');
      await unlock(page, frame);
      if (load === 0) await frame.locator('[data-language=en]').click();
      await frame.locator('[data-start-voice]').waitFor();
      await frame.getByRole('button', {name:'Home',exact:true}).click();
      await frame.locator('#viewport [data-app="saathi"]').waitFor();
      const current = await page.evaluate(key => JSON.parse(localStorage.getItem(key)), oldStore + '-saathi');
      assert.equal(current.saathiShortcutAdded, true);
      assert.deepEqual(current.home.pages[0], [...first.slice(0,-1), {type:'app',app:'saathi',x:4,y:4}]);
      assert.deepEqual(current.home.pages[1], [...second, {...first.at(-1),x:1,y:0}]);
      assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), oldStore), original);
      if (load === 0) await page.reload();
    }
    console.log('PASS importing a full saved layout, unlocking into Saathi and preserving shortcuts across refresh');
  } finally { await page.close(); }
}

async function main() {
  const browser = await chromium.launch({channel});
  try {
    for (const [width, height] of [[1366, 800], [390, 844]]) {
      const page = await browser.newPage({viewport: {width, height}, hasTouch:width < 500});
      const requests = [], errors = [];
      page.on('request', req => { if (req.url().includes('saathi-demo-api.vercel.app')) requests.push(req.url()); });
      page.on('pageerror', e => { errors.push(e.message); console.error(e.message); });
      await page.goto(address);
      await navigate(page, page.frameLocator('iframe'));
      assert.deepEqual(requests, []);
      assert.deepEqual(errors, []);
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
      console.log('PASS navigation, fullscreen, refresh and idle privacy at width', width);
      await page.close();
    }
    await migratedLayout(browser);
  } finally {
    await browser.close();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
