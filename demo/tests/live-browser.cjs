// Explicit opt-in smoke test. Uses the configured backend and incurs API usage.
const assert = require('node:assert/strict');
const {chromium} = require('playwright');

async function main() {
  const wav = process.env.SAATHI_MIC_WAV;
  const args = wav ? ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream',
    '--use-file-for-fake-audio-capture=' + wav] : [];
  const browser = await chromium.launch({channel: process.env.PLAYWRIGHT_CHANNEL || (process.platform === 'win32' ? 'msedge' : undefined), args});
  try {
    const page = await browser.newPage({viewport: {width: 1280, height: 960}, permissions: wav ? ['microphone'] : []});
    page.on('response', res => {
      if (new URL(res.url()).hostname === 'saathi-demo-api.vercel.app') console.log(res.status(), new URL(res.url()).pathname);
    });
    await page.goto(process.env.DEMO_URL || 'http://127.0.0.1:5173/');
    const f = page.frameLocator('iframe');
    await f.locator('[data-language=en]').click();
    await f.locator('[data-guide-options] summary').click();
    await f.locator('[data-pref=readAloud]').uncheck();
    await f.locator('[data-guide-options] summary').click();
    if (wav) {
      await f.locator('[data-start-voice]').click();
      const finish = f.getByRole('button', {name: 'Finish speaking'});
      await finish.waitFor();
      // Allow the synthetic utterance to play through the browser microphone.
      await page.waitForTimeout(Number(process.env.SAATHI_AUDIO_MS || 3600));
      if (await finish.isVisible()) {
        try { await finish.click({timeout: 1200}); }
        catch (error) {
          if (await finish.isVisible()) throw error;
        }
      }
    } else {
      await f.locator('[data-toggle-input]').click();
      await f.getByLabel('Your goal').fill('Find the stopwatch in Clock');
      await f.getByRole('button', {name:'Agree and start guide'}).click();
    }
    const card = f.locator('.saathi-card');
    for (let n = 0; n < 12; n++) {
      await card.locator('[data-guide=ask], [data-guide=retry], [data-guide=resume], [data-guide=reply]').first().waitFor({state:'attached',timeout:100000});
      const line = await card.getByRole('status').innerText();
      console.log('Guide:', line);
      assert.equal(await card.locator('[data-guide=retry], [data-guide=resume]').count(), 0);
      const done = card.getByRole('button', {name:'Done',exact:true});
      const reached = wav
        ? await f.locator('#screen.view-settings .ngst-abtitle').filter({hasText:/^Display$/}).isVisible()
        : await f.locator('#screen.view-clock .ngck-p-stopwatch .ngck-ctime.sw').isVisible();
      if (await done.isVisible()) {
        assert.ok(reached, 'Guide completed before the requested subpage was visible.');
        await done.click();
        console.log('PASS live browser guide');
        return;
      }
      if (await card.locator('[data-guide=reply]').isVisible()) {
        await card.locator('[data-guide=reply]').click();
        await card.getByRole('textbox').fill(reached ? 'Yes.' : wav ? 'I still need to open the Display page in Settings.' : 'I still need to see the stopwatch in Clock.');
        await card.getByRole('button',{name:'Send',exact:true}).click();
      } else if (wav && /\b(?:type|enter)\b/i.test(line) && await f.locator('.ngse-q').isVisible()) {
        await f.locator('.ngse-q').fill('Display');
        const finished = card.getByRole('button',{name:'Finished typing',exact:true});
        if (await finished.isVisible()) await finished.click();
      } else {
        const target = f.locator('.saathi-outline:not([hidden])');
        if (!(await target.isVisible())) {
          // The native API may return an informational system-navigation cue
          // without a target. Only act on the control the message actually names.
          const match = line.match(/(?:use|tap|press|open|select)\s+(?:(?:the|system|android)\s+)*(home|apps|settings|display|clock|stopwatch)\b/i);
          const control = match && f.getByRole('button',{name:new RegExp('^'+match[1]+'$','i')}).first();
          if (!control || !(await control.isVisible())) throw new Error('Manual action needed: '+line);
          await control.click();
          await page.waitForTimeout(850);
          continue;
        }
        const box = await target.boundingBox();
        const direction = await card.locator('.saathi-cue').getAttribute('data-gesture');
        if (direction === 'tap') {
          await page.mouse.click(box.x+box.width/2, box.y+box.height/2);
        } else {
          const x = box.x+box.width/2, y = box.y+box.height/2;
          const phone = await f.locator('#screen').boundingBox();
          await page.mouse.move(x,y);
          if (box.height < 0.1 * phone.height || /left|right/.test(direction)) {
            const dx = direction==='swipe_left' ? -.38*phone.width : direction==='swipe_right' ? .38*phone.width : 0;
            const dy = direction==='swipe_down' ? .65*phone.height : 0;
            await page.mouse.down();
            await page.mouse.move(x+dx,y+dy,{steps:15});
            await page.mouse.up();
          } else {
            await page.mouse.wheel(0, direction === 'swipe_down' ? -240 : 240);
          }
        }
      }
      await page.waitForTimeout(850);
    }
    throw new Error('Live guide did not finish within the step budget.');
  } finally { await browser.close(); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
