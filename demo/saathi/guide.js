/* Saathi is a simulator app. The guide belongs to the phone and outlives the app view. */
(() => {
  'use strict';
  if (!document.documentElement.classList.contains('saathi-embed')) return;

  const preferences = {readAloud:true, deviceVoice:false, handsFree:true, shareScreenshots:true, language:'en'};
  try { Object.assign(preferences, JSON.parse(localStorage.getItem('saathi-voice-preferences') || '{}')); } catch {}
  if (preferences.language !== 'hi') preferences.language = 'en';
  const welcome = {
    en: {
      brand:'Saathi', title:'How can I help?',
      speak:'Tap to speak', speakLabel:'Tap to speak and start a guide', finish:'Tap to finish', listening:'Listening…', example:'Try saying “Find the stopwatch in Clock.”',
      type:'Type instead', useVoice:'Use microphone', start:'Start guide', placeholder:'Find the stopwatch in Clock', field:'Your goal', submit:'Agree and start guide',
      options:'Voice & privacy', read:'Read aloud with an AI-generated voice', device:'Use device voice instead of OpenAI',
      notice:'Starting a guide shares your request and visible screen labels with OpenAI.',
      visualNotice:'Starting a guide shares your request, screen labels and pictures of the simulated phone with OpenAI.',
      screenshots:'Share simulated phone screenshots',
      privacy:'While the hands-free microphone is on, OpenAI receives live audio to recognize when you speak. OpenAI also processes your questions, screen titles and visible control labels. Labels may contain personal information. Typed field values and notification messages stay private. Saathi may look up public app documentation. You make every tap and swipe.',
      active:'Your current guide', stop:'Stop guide', language:'Guide language'
    },
    hi: {
      brand:'साथी', title:'मैं कैसे मदद करूँ?',
      speak:'बोलने के लिए टैप करें', speakLabel:'बोलने के लिए टैप करें और गाइड शुरू करें', finish:'पूरा करने के लिए टैप करें', listening:'साथी सुन रहा है…', example:'कहकर देखें “घड़ी में स्टॉपवॉच ढूँढो।”',
      type:'लिखकर बताएँ', useVoice:'बोलकर बताएँ', start:'गाइड शुरू करें', placeholder:'घड़ी में स्टॉपवॉच ढूँढो', field:'आपका लक्ष्य', submit:'सहमत हूँ, गाइड शुरू करें',
      options:'आवाज़ और गोपनीयता', read:'एआई की आवाज़ में निर्देश सुनें', device:'OpenAI की जगह फ़ोन की आवाज़ इस्तेमाल करें',
      notice:'गाइड शुरू करने पर आपका अनुरोध और स्क्रीन पर दिखने वाले बटनों के नाम OpenAI को भेजे जाते हैं।',
      visualNotice:'गाइड शुरू करने पर आपका अनुरोध, स्क्रीन पर दिखने वाले बटनों के नाम और इस सिम्युलेटेड फ़ोन के स्क्रीनशॉट OpenAI को भेजे जाते हैं।',
      screenshots:'सिम्युलेटेड फ़ोन के स्क्रीनशॉट साझा करें',
      privacy:'हैंड्स-फ़्री माइक्रोफ़ोन चालू होने पर आपकी बात पहचानने के लिए OpenAI को लाइव ऑडियो भेजा जाता है। OpenAI आपके सवाल, स्क्रीन के शीर्षक और उस पर दिखने वाले विकल्पों के नाम संसाधित करता है। इन नामों में निजी जानकारी हो सकती है। फ़ोन के फ़ॉर्म में लिखी जानकारी और सूचनाओं के संदेश निजी रहते हैं। साथी ऐप की सार्वजनिक मदद सामग्री देख सकता है। हर टैप और स्वाइप आप खुद करते हैं।',
      active:'आपकी मौजूदा गाइड', stop:'गाइड बंद करें', language:'गाइड की भाषा'
    }
  };
  let phone, guide, layer, card, outline, timer, recording, draft = '', startError = '';
  let choosingLanguage = preferences.languageChosen !== true, typing = false;
  let ticket = new AbortController();
  let listener = null, micStatus = 'off', audible = null;
  let cardPosition = 'bottom';
  const read = () => window.SaathiReader.read(phone);
  const escape = value => phone.safe(value ?? '');
  const button = (id, label) => '<button type="button" data-guide="' + id + '">' + escape(tr(label)) + '</button>';
  const logo = '../../../saathi-handshake.png';

  function savePreferences() {
    try { localStorage.setItem('saathi-voice-preferences', JSON.stringify(preferences)); } catch {}
  }
  function appView() {
    const lang = preferences.language, copy = welcome[lang];
    if (choosingLanguage && !guide) {
      return `<section class="saathi-app saathi-picker" data-saathi-app aria-label="Saathi" lang="en">
        <div class="saathi-picker-body">
          <div class="saathi-picker-mark" aria-hidden="true"><img src="${logo}" alt=""></div>
          <div class="saathi-picker-brand">Saathi <span aria-hidden="true">·</span> <span lang="hi">साथी</span></div>
          <h1 id="saathi-language-prompt"><span lang="en">Choose your language</span><span lang="hi">अपनी भाषा चुनें</span></h1>
          <div class="saathi-choices" role="group" aria-labelledby="saathi-language-prompt">
            <button type="button" data-language="en" lang="en"><i aria-hidden="true">A</i>English <b aria-hidden="true">›</b></button>
            <button type="button" data-language="hi" lang="hi"><i aria-hidden="true">अ</i>हिन्दी <b aria-hidden="true">›</b></button>
          </div>
        </div></section>`;
    }
    return `<section class="saathi-app saathi-start" data-saathi-app aria-label="${copy.brand}" lang="${lang}">
      <header><div class="saathi-brand"><img src="${logo}" alt=""><strong>${copy.brand}</strong></div>
        ${guide ? '' : `<button type="button" data-change-language aria-label="${copy.language}">${lang === 'hi' ? 'हिन्दी' : 'English'}<i aria-hidden="true"></i></button>`}
      </header>
      ${guide ? `<div class="saathi-welcome"><h1>${copy.active}</h1><p>${escape(draft)}</p>
        <button type="button" data-saathi-stop>${copy.stop}</button></div>` : `
      <form data-saathi-start>
        <div class="saathi-main"><div class="saathi-welcome"><h1>${copy.title}</h1></div>
          <button type="button" class="saathi-talk" data-start-voice aria-label="${copy.speakLabel}" ${typing ? 'hidden' : ''}>
            <span class="saathi-mic" aria-hidden="true"><img src="assets/ea9-quantum_ic_keyboard_voice_white_24.png" alt=""></span>
            <strong>${copy.speak}</strong><span class="saathi-example">${copy.example}</span>
          </button>
          <div class="saathi-compose" ${typing ? '' : 'hidden'}>
            <label for="saathi-goal">${copy.field}</label>
            <textarea id="saathi-goal" rows="3" lang="${lang}" maxlength="400" placeholder="${copy.placeholder}">${escape(draft)}</textarea>
            <button type="submit" aria-label="${copy.submit}" ${draft.trim() ? '' : 'disabled'}>${copy.start}</button>
          </div>
          <p role="status" class="saathi-error">${escape(tr(startError))}</p>
          <button type="button" class="saathi-mode" data-toggle-input>${typing ? copy.useVoice : copy.type}</button>
        </div>
        <div class="saathi-footer"><label class="saathi-check"><input type="checkbox" data-pref="handsFree"${preferences.handsFree ? ' checked' : ''}>${escape(tr('Hands-free microphone during guide'))}</label><p class="saathi-notice">${preferences.shareScreenshots ? copy.visualNotice : copy.notice}</p>
          <details data-guide-options><summary>${copy.options}</summary><div class="saathi-options">
            <label class="saathi-check"><input type="checkbox" data-pref="readAloud"${preferences.readAloud ? ' checked' : ''}>${copy.read}</label>
            <label class="saathi-check" data-device-option ${preferences.readAloud ? '' : 'hidden'}><input type="checkbox" data-pref="deviceVoice"${preferences.deviceVoice ? ' checked' : ''}>${copy.device}</label>
            <label class="saathi-check"><input type="checkbox" data-pref="shareScreenshots"${preferences.shareScreenshots ? ' checked' : ''}>${copy.screenshots}</label>
            <p>${copy.privacy}</p></div></details>
        </div>
      </form>`}</section>`;
  }

  function mountApp(c, root) {
    if (choosingLanguage && !guide) {
      for (const choice of root.querySelectorAll('[data-language]')) {
        choice.onclick = () => {
          preferences.language = choice.dataset.language;
          preferences.languageChosen = true;
          choosingLanguage = false; startError = '';
          savePreferences();
          c.render();
          c.el.viewport.querySelector(typing ? '#saathi-goal' : '[data-start-voice]')?.focus({preventScroll:true});
        };
      }
      return;
    }
    const stop = root.querySelector('[data-saathi-stop]');
    if (stop) { stop.onclick = end; return; }
    const form = root.querySelector('[data-saathi-start]');
    const field = form.querySelector('textarea');
    field.oninput = () => {
      draft = field.value.slice(0, 400);
      form.querySelector('[type=submit]').disabled = !draft.trim();
    };
    form.onsubmit = event => {
      event.preventDefault();
      if (!guide && typing && draft.trim()) {
        if (preferences.readAloud && !preferences.deviceVoice) window.SaathiVoice.activate();
        begin(draft);
      }
    };
    root.querySelector('[data-change-language]').onclick = () => {
      if (recording) return;
      choosingLanguage = true;
      c.render();
      c.el.viewport.querySelector('[data-language="'+preferences.language+'"]')?.focus({preventScroll:true});
    };
    form.querySelector('[data-toggle-input]').onclick = () => {
      if (recording) return;
      typing = !typing; startError = '';
      c.render();
      c.el.viewport.querySelector(typing ? '#saathi-goal' : '[data-start-voice]')?.focus({preventScroll:true});
    };
    form.querySelectorAll('[data-pref]').forEach(input => {
      input.onchange = () => {
        preferences[input.dataset.pref] = input.checked;
        const copy = welcome[preferences.language];
        form.querySelector('.saathi-notice').textContent = preferences.shareScreenshots ? copy.visualNotice : copy.notice;
        form.querySelector('[data-device-option]').hidden = !preferences.readAloud;
        savePreferences();
      };
    });
    form.querySelector('[data-start-voice]').onclick = () => {
      if (recording) recording.mic?.finish();
      else recordTurn();
    };
  }

  function updateStartMic(state) {
    const mic = phone?.el.viewport.querySelector('[data-start-voice]');
    if (!mic) return;
    const copy = welcome[preferences.language], listening = state === 'recording';
    mic.classList.toggle('listening', listening);
    mic.disabled = Boolean(state) && !listening;
    mic.setAttribute('aria-label', listening ? copy.finish : copy.speakLabel);
    mic.querySelector('strong').textContent = listening ? copy.finish : copy.speak;
    mic.querySelector('.saathi-example').textContent = listening ? copy.listening : copy.example;
    for (const choice of mic.closest('[data-saathi-app]').querySelectorAll('[data-change-language],[data-toggle-input]')) {
      choice.disabled = Boolean(state);
    }
  }
  function remember(text) {
    guide.history.push(text.slice(0, 400));
    if (guide.history.length > 6) guide.history.shift();
  }
  function tr(text) {
    return window.SaathiStrings.translate(text, preferences.language);
  }
  function localError(error, fallback) {
    const message = error?.message || fallback;
    const translated = tr(message);
    return preferences.language === 'hi' && translated === message ? tr(fallback) : translated;
  }
  function invalidate() {
    ticket.abort();
    recording?.mic?.cancel();
    recording = null;
    window.SaathiVoice.stop();
    ticket = new AbortController();
  }
  function end() {
    clearInterval(timer);
    stopListening();
    invalidate();
    window.SaathiVoice.clear();
    window.SaathiReader.clear?.();
    guide = null; draft = ''; startError = ''; typing = false;
    layer.hidden = true;
    card.replaceChildren();
    outline.hidden = true;
    if (phone.ui.view === 'saathi') phone.render();
  }
  function begin(text) {
    if (!text.trim()) return;
    clearInterval(timer);
    invalidate();
    if (!guide) cardPosition = 'bottom';
    draft = text.trim().slice(0, 400);
    startError = '';
    guide = Object.assign(guide || {}, {
      id: crypto.randomUUID(), goal: draft, history: [], discussion: [], confirmed: new Set(),
      route: null, clarification: '', attempts: [], recovered: new Set(), reason: 'Start the guide.',
      passId: crypto.randomUUID(), screenKey: null, phase: 'waiting', step: null,
      observation: null, settledAt: 0, awaiting: null, answer: '', action: null,
      finished:false, nextPrompt:'',
      forcedPosition: !!guide?.pin, edited: null
    });
    document.activeElement?.blur();
    phone.render();
    present('Preparing your guide…', '', {loading:true});
    timer = setInterval(inspect, 180);
    inspect();
    startListening();
  }
  function requestBody(observation) {
    const context = guide.clarification ? [guide.clarification, ...guide.history.slice(-5)] : guide.history.slice();
    return { goal: guide.goal, language: preferences.language, context, screen: observation.screen, supportsSignInHandoff: true,
      route: guide.route, confirmed: [...guide.confirmed] };
  }
  function current(signal, key) {
    if (signal.aborted || !guide || guide.pause || document.hidden) return false;
    const now = read();
    // The closing conversation has no screen target. Navigation can change
    // the screen key while the final words are being synthesized or heard.
    return !now.private && (guide.finished || now.key === key);
  }
  async function postScreen(path, body, observation, signal) {
    let image;
    if (preferences.shareScreenshots && !observation.private) {
      try {
        const {capture} = await import('./screenshot.js');
        if (current(signal, observation.key)) image = await capture(phone, observation, signal);
      } catch { /* Guidance also works with the screen reader alone. */ }
    }
    if (!current(signal, observation.key)) throw new DOMException('Screen changed', 'AbortError');
    return window.SaathiAPI.post(path, image && preferences.shareScreenshots ? {...body, screenshot:image} : body, signal);
  }
  function acceptResponse(signal, key) {
    if (current(signal, key)) return true;
    // If a response arrives between two polls, invalidate it and schedule the new screen now.
    if (!signal.aborted && guide && !guide.pause && !document.hidden) inspect();
    return false;
  }
  function narration(text, {privateStep = false, repeat = false, audio, reveal} = {}) {
    if ((!preferences.readAloud && !repeat) || !guide || !text) { reveal?.(); return; }
    const signal = ticket.signal, key = guide.screenKey, paused = guide.pause;
    const valid = () => privateStep ? !signal.aborted && !document.hidden && guide?.pause === paused : current(signal, key);
    const line = {text:tr(text), until:Infinity};
    const onStart = () => {
      if (!valid()) return;
      audible = line;
      reveal?.();
    };
    const playing = audio ? window.SaathiVoice.play(audio, signal, valid, onStart) :
      window.SaathiVoice.narrate(tr(text), {language:preferences.language, device:preferences.deviceVoice, privateStep, repeat, signal, current:valid, onStart});
    card.querySelector('[data-audio-help]')?.remove();
    const unavailable = () => {
      if (!valid() || !(guide.pause || ['ready','complete'].includes(guide.phase))) return;
      const help = document.createElement('div');
      help.dataset.audioHelp = '';
      const device = privateStep || preferences.deviceVoice;
      help.textContent = tr(device ? 'Device narration is unavailable for this language.' : 'Audio could not play.');
      if (!privateStep) {
        help.insertAdjacentHTML('beforeend', device ? button('cloud-voice','Use AI voice') : button('repeat','Play audio'));
      }
      card.querySelector('[data-audio-help]')?.remove();
      card.appendChild(help);
    };
    playing.then(played => { if (!played) unavailable(); }, error => {
      if (error.name !== 'AbortError') unavailable();
    }).finally(() => { line.until = performance.now() + 1100; });
  }
  function resetScreen(now) {
    invalidate();
    guide.screenKey = now.key; guide.observation = now;
    guide.settledAt = performance.now(); guide.phase = 'waiting';
    guide.step = null; guide.answer = ''; guide.failedQuestion = ''; guide.awaiting = null; guide.forcedPosition = !!guide.pin;
    guide.edited = null;
    outline.hidden = true;
    present(guide.reason ? 'Preparing your guide…' : 'Reading this screen…', '', {loading:true});
  }
  function pause(kind, message, origin = null, step = null, observation = null) {
    stopListening();
    invalidate();
    guide.pause = {kind, origin}; guide.phase = 'paused';
    guide.screenKey = null;
    if (!guide.finished) guide.step = null;
    guide.observation = null;
    guide.action = null; guide.awaiting = null; guide.answer = '';
    outline.hidden = true;
    const action = button('resume', kind === 'signin' ? 'Resume' : 'Done');
    present('Guidance paused.', action);
    narration(message, {privateStep:true, reveal() {
      present(message, action, {cue:gestureCue(step?.gesture)});
      if (step && phone.ui.view === origin) {
        const target = window.SaathiReader.ground(observation, step);
        if (target?.isConnected) {
          guide.pause.target = target;
          guide.pause.step = step;
          positionHighlight(observation, step);
        }
      }
    }});
  }
  function inspect() {
    if (!guide || document.hidden) return;
    if (guide.pause) {
      if (guide.pause.target) layoutHighlight(guide.pause.target,guide.pause.step);
      return;
    }
    const now = read();
    if (now.private) {
      pause('private', 'Guidance is paused for privacy. Leave this screen, then tap Done.');
      return;
    }
    if (guide.finished) return;
    if (now.key !== guide.screenKey) {
      resetScreen(now);
      return;
    }
    guide.observation = now;
    if (guide.phase === 'waiting' && performance.now() - guide.settledAt >= 260) {
      if (guide.action) {
        const last = guide.attempts.at(-1);
        const attempt = {...guide.action, to: now.key};
        guide.action = null;
        guide.attempts.push(attempt);
        if (guide.attempts.length > 12) guide.attempts.shift();
        if (attempt.from === attempt.to && last?.from === attempt.from && last.to === attempt.to && last.label === attempt.label && !guide.reason) {
          replan('The user tried the same action twice without changing the screen.');
          return;
        }
      }
      advise(now);
    } else if (guide.step && guide.phase === 'ready' && !recording) positionHighlight(now);
  }
  function present(message, actions = '', options = {}) {
    layer.hidden = false;
    layer.querySelector('.saathi-loader').hidden = !options.loading;
    unanchor();
    outline.hidden = true;
    card.classList.toggle('saathi-card-top', guide?.phase === 'editing' || cardPosition === 'top');
    card.classList.toggle('saathi-card-voice', !!recording);
    card.lang = preferences.language;
    card.setAttribute('aria-label', tr('Saathi guide'));
    const controls = guide ? '<button type="button" data-guide="more" aria-expanded="false" aria-controls="saathi-options">'+escape(tr('More'))+'</button>' +
      button('stop',guide.finished && !guide.pause ? 'Done' : 'Stop') : '';
    const secondary = guide ? (options.secondary || '') +
      (guide.pause ? '' : button('mic',micLabel()) + (guide.finished ? '' : button('redirect','Change goal'))) +
      button('move','Move') : '';
    card.innerHTML = `<div class="saathi-card-head"><strong>${escape(tr('Saathi'))}</strong><div>${controls}</div></div>
      <div class="saathi-instruction">${options.cue || ''}<p role="status">${escape(tr(message))}</p></div>${options.extra || ''}
      ${actions ? '<div class="saathi-actions">' + actions + '</div>' : ''}
      ${secondary ? '<div id="saathi-options" class="saathi-actions" hidden>'+secondary+'</div>' : ''}`;
    applyCardPosition();
    setMicStatus(micStatus);
  }
  function unanchor() {
    delete layer.dataset.side;
    card.classList.remove('saathi-anchored');
    card.classList.toggle('saathi-card-top', cardPosition === 'top');
    card.style.removeProperty('left');
    card.style.removeProperty('top');
    card.style.removeProperty('max-height');
  }
  const clamp = (value, low, high) => Math.max(low, Math.min(value, high));
  function applyCardPosition() {
    const pin = guide?.pin;
    card.classList.toggle('saathi-pinned',!!pin);
    if (!pin) return;
    card.style.setProperty('--pin-x',pin.x*100+'%');
    card.style.setProperty('--pin-y',pin.y*100+'%');
  }
  function pinCard(x,y) {
    guide.pin = {x:clamp(x,0,1),y:clamp(y,0,1)};
    guide.forcedPosition = true;
    unanchor();
    applyCardPosition();
  }
  function positionHighlight(now, step = guide?.step) {
    layoutHighlight(window.SaathiReader.ground(now,step), step);
  }
  function layoutHighlight(target, step) {
    const box = window.SaathiReader.geometry(target, phone.el.screen);
    if (!box) { outline.hidden = true; unanchor(); return; }
    const bounds = layer.getBoundingClientRect();
    const gap = parseFloat(getComputedStyle(layer).columnGap);
    const status = document.getElementById('status-bar').getBoundingClientRect();
    const nav = document.getElementById('nav-bar').getBoundingClientRect();
    const keyboard = phone.el.screen.querySelector('.ngboard')?.getBoundingClientRect();
    const safeTop = Math.max(0,status.height ? status.bottom - bounds.top : 0) + gap;
    const safeBottom = Math.min(bounds.bottom, nav.height ? nav.top : bounds.bottom, keyboard?.top ?? bounds.bottom) - bounds.top - gap;
    let x = box.left - bounds.left, y = box.top - bounds.top;
    let w = box.right - box.left, h = box.bottom - box.top;
    const compactSpot = () => {
      const spotWidth = Math.min(w,9 * gap), spotHeight = Math.min(h,6 * gap);
      x += (w - spotWidth) / 2;
      y += (h - spotHeight) / 2;
      w = spotWidth; h = spotHeight;
    };
    if (step.kind === 'scroll') {
      const bottom = Math.min(y + h,safeBottom);
      y = Math.max(y,safeTop);
      h = bottom - y;
      if (h <= 0) { outline.hidden = true; unanchor(); return; }
      compactSpot();
    }
    if (!guide.forcedPosition) {
      card.classList.add('saathi-anchored');
      const width = card.offsetWidth;
      let height = Math.min(card.scrollHeight + card.offsetHeight - card.clientHeight, Math.max(1,safeBottom - safeTop));
      const below = () => safeBottom - (y + h + gap);
      const above = () => y - gap - safeTop;
      const right = bounds.width - 2 * gap - (x + w) >= width;
      const left = x - 2 * gap >= width;
      if (Math.max(above(),below()) < height && !right && !left) {
        // Keep a usable touch spot inside a large control and give the card the other side.
        const nearTop = y + h / 2 < (safeTop + safeBottom) / 2;
        const edge = nearTop ? y : y + h;
        compactSpot();
        y = nearTop ? edge : edge - h;
        height = Math.min(height, Math.max(1,above(),below()));
      }
      const side = below() >= height ? 'below' : above() >= height ? 'above' : right ? 'right' : 'left';
      const centerX = x + w / 2, centerY = y + h / 2;
      const cardX = clamp(side === 'right' ? x + w + gap : side === 'left' ? x - gap - width : centerX - width / 2, gap, bounds.width - width - gap);
      const cardY = clamp(side === 'below' ? y + h + gap : side === 'above' ? y - gap - height : centerY - height / 2, safeTop, safeBottom - height);
      Object.assign(card.style,{left:cardX+'px', top:cardY+'px', maxHeight:height+'px'});
      layer.dataset.side = side;
      const tipX = side === 'right' ? cardX : side === 'left' ? cardX + width : clamp(centerX, cardX + 2*gap, cardX + width - 2*gap);
      const tipY = side === 'below' ? cardY : side === 'above' ? cardY + height : clamp(centerY,cardY + 2*gap,cardY + height - 2*gap);
      layer.style.setProperty('--tip-x',tipX+'px');
      layer.style.setProperty('--tip-y',tipY+'px');
      cardPosition = cardY + height / 2 < bounds.height / 2 ? 'top' : 'bottom';
    }
    Object.assign(outline.style,{left:x+'px',top:y+'px',width:w+'px',height:h+'px'});
    outline.hidden = false;
  }
  function gestureCue(gesture) {
    const angles = {swipe_right:0, swipe_down:90, swipe_left:180, swipe_up:270};
    if (gesture !== 'tap' && !Object.hasOwn(angles,gesture)) return '';
    const mark = gesture === 'tap' ? '<circle class="saathi-ripple" r="10"/>' :
      '<path transform="rotate('+angles[gesture]+')" d="M-15 0h30m-5 -5 5 5-5 5"/>';
    return `<span class="saathi-cue" data-gesture="${gesture}" aria-hidden="true"><svg viewBox="-29 -28 58 66" focusable="false">${mark}
      <path class="saathi-hand" d="M-3 1C-3-3 3-3 3 1V7L9 8Q13 9 12 14L11 19H1L-6 11Q-8 7-5 7L-3 9Z"/></svg>${escape(tr(gesture.replace('_',' ')))}</span>`;
  }
  function showStep(speak = false, audio) {
    const step = guide.step;
    if (!step) return;
    if (step.kind === 'complete') { finishGuide(step.message); return; }
    const now = read();
    if (now.private || now.key !== guide.screenKey) { inspect(); return; }
    const message = guide.answer || step.message;
    if (speak && preferences.readAloud) {
      guide.phase = 'preparingAudio';
      outline.hidden = true;
      present('Preparing narration…', guide.answer ? button('back','Back to step') : '', {loading:true});
      narration(message, {audio, reveal: () => {
        if (guide.phase === 'preparingAudio' && guide.step === step) showStep();
      }});
      return;
    }
    guide.phase = 'ready';
    let actions = guide.answer ? button('back','Back to step') : '';
    if (step.kind === 'clarify' && !guide.answer) actions += button('reply','Reply');
    if (finalQuestion(step)) actions += button('satisfied','Yes, that worked');
    let secondary = button('ask','Ask') + button('voice','Speak') + button('repeat',preferences.readAloud ? 'Repeat' : 'Listen');
    if (!guide.reason) secondary += button('stuck','I’m stuck');
    const field = now.screen.controls.find(c => c.role === 'TextField' && c.states?.includes('focused'));
    if (field && (guide.edited === field.id || step.targetId === field.id || step.kind === 'info')) actions += button('typed','Finished typing');
    const links = (step.sources || []).filter(s => {
      try { return new URL(s.url).protocol === 'https:'; } catch { return false; }
    }).map(s => '<a target="_blank" rel="noopener noreferrer" href="' + escape(s.url) + '">' + escape(s.title) + '</a>').join(' ');
    present(message, actions, {secondary, cue: !guide.answer && gestureCue(step.gesture), extra: links ? '<div class="saathi-sources">' + links + '</div>' : ''});
    positionHighlight(now);
  }
  function replan(reason) {
    if (guide.recovered.has(guide.screenKey)) {
      guide.reason = 'The user clarified a repeated obstacle.';
      guide.step = {kind:'clarify',message:'What happened when you tried the last step?'};
      showStep(true);
      return;
    }
    guide.recovered.add(guide.screenKey);
    const recent = guide.attempts.slice(-3).map(a=>a.label).join(', ');
    guide.reason = (reason + (recent ? ' Recent attempts: '+recent : '')).slice(0, 300);
    guide.passId = crypto.randomUUID();
    guide.attempts = []; guide.action = null;
    resetScreen(read());
  }
  async function advise(now) {
    const signal = ticket.signal, key = now.key;
    guide.phase = 'busy';
    try {
      if (guide.reason) {
        const plan = {...requestBody(now),guideId:guide.id,passId:guide.passId,reason:guide.reason,phase:'draft'};
        let result = await postScreen('/plan', plan, now, signal);
        if (!acceptResponse(signal,key)) return;
        if (result.question) {
          guide.step = {kind:'clarify',message:result.question};
          showStep(true); return;
        }
        if (result.researchPending && result.continuation) {
          // Research is optional. An expired continuation or unavailable lookup keeps the draft.
          try {
            const researched = await window.SaathiAPI.post('/plan',{...plan,route:result.route,phase:'research',continuation:result.continuation},signal);
            if (researched.route) result = researched;
          } catch { if (signal.aborted) return; }
          if (!acceptResponse(signal,key)) return;
        }
        if (!result.route?.milestones?.length) throw Error('Saathi could not prepare a route.');
        guide.route = result.route;
        guide.reason = '';
      }
      const step = await postScreen('/step',requestBody(now),now,signal);
      if (!acceptResponse(signal,key)) return;
      const fresh = read();
      if (!['highlight','sign_in','scroll','clarify','info','complete'].includes(step.kind) || !step.message) throw Error('Saathi could not read this instruction.');
      const target = window.SaathiReader.ground(fresh,step);
      if ((step.replan && !finalQuestion(step)) || (['highlight','sign_in','scroll'].includes(step.kind) && !target)) {
        replan('The suggested action could not be matched to a visible control.'); return;
      }
      for (const milestone of step.confirmed || []) {
        if (guide.route.milestones.includes(milestone) && !guide.confirmed.has(milestone)) {
          guide.confirmed.add(milestone); guide.attempts = []; guide.recovered.clear();
        }
      }
      const label = fresh.screen.controls.find(c=>c.id===step.targetId)?.label || step.gesture;
      if (label && guide.attempts.some(a => a.from === key && a.to !== key && a.label === label)) {
        replan('The route returned to a previously attempted action.'); return;
      }
      if (step.kind === 'sign_in') {
        const origin = phone.ui.view;
        pause('signin',step.message + ' ' + tr('Return to this app and tap Resume when you are ready.'),origin,step,fresh);
        return;
      }
      if (step.kind === 'complete' && !guide.confirmed.has(guide.route.milestones.at(-1))) {
        guide.step = {kind:'clarify',message:'Have you reached your goal?',confirmingCompletion:true};
      } else guide.step = step;
      remember('Suggested (unconfirmed): '+step.message);
      showStep(true);
    } catch (error) { if (acceptResponse(signal,key)) reportError(error); }
  }
  function reportError(error) {
    guide.phase = 'error';
    outline.hidden = true;
    present(localError(error, 'Guidance is unavailable. Please try again.'),button('retry','Retry'));
  }
  function finalQuestion(step) {
    if (!step || step.kind !== 'clarify') return false;
    if (/^(Did the app show the result you expected\?|क्या ऐप में वह नतीजा दिखा जो आप चाहते थे\?)/u.test(step.message)) return true;
    return step.confirmingCompletion || /(?:\b(?:reach(?:ed)? your goal|get (?:the|your) desired (?:result|outcome)|reach the result you wanted|(?:find|found|get|got) what you (?:wanted|needed)|are you satisfied|did that (?:work|solve your problem)|is the task (?:complete|finished))\b|मनचाहा नतीजा मिला|वह नतीजा मिला|आपका काम हो गया|क्या आप संतुष्ट)/iu.test(step.message);
  }
  function confirmsGoal(value) {
    const reply = value.normalize('NFC').toLowerCase().replaceAll('’',"'").replaceAll('हां','हाँ')
      .replace(/[,.!।॥،]+/g,' ').replace(/\s+/g,' ').trim();
    if (/[?]|\b(?:but|except|not|yet|however|unless|if)\b|नहीं|लेकिन|मगर/u.test(reply)) return false;
    const answer = reply.replace(/(?: thank you| thanks| धन्यवाद| शुक्रिया)$/u,'').replace(/^(?:yes|yep|yeah|हाँ जी|जी हाँ|हाँ) /u,'');
    if (/^(?:(?:i'm|i am) (?:completely |very )?satisfied(?: with (?:the|this) (?:result|outcome))?|(?:that|it|this) worked(?: perfectly| for me)?|(?:i (?:got|found|have)|that's) (?:exactly )?what i (?:wanted|needed)|i (?:reached|achieved) my goal|मैं संतुष्ट (?:हूँ|हूं)|(?:मेरा काम|मेरा लक्ष्य) पूरा हो गया(?: है)?|मुझे मनचाहा नतीजा मिल गया(?: है)?)$/u.test(answer)) return true;
    return finalQuestion(guide.step) && /^(?:yes|yeah|yep|absolutely|correct|i did|done|completed|it did|that's right|i am|हाँ|हाँ जी|जी हाँ|(?:मेरा )?(?:काम )?हो गया(?: है)?)$/u.test(answer);
  }
  const moreHelp = 'Can I help with anything else?';
  function closingText() {
    return guide.nextPrompt === moreHelp ? tr(guide.step.message)+' '+tr(moreHelp) : tr(guide.nextPrompt);
  }
  function showClosing(speak = false) {
    const render = () => {
      guide.phase = 'complete';
      const withResult = guide.nextPrompt === moreHelp;
      present(withResult ? guide.step.message : guide.nextPrompt,
        button('reply','Reply'),
        {secondary:button('voice','Speak') + button('repeat',preferences.readAloud ? 'Repeat' : 'Listen'), extra:withResult ? '<p>'+escape(tr(moreHelp))+'</p>' : ''});
    };
    if (!speak || !preferences.readAloud) { render(); return; }
    guide.phase = 'preparingAudio';
    present('Preparing narration…', '', {loading:true});
    narration(closingText(),{reveal:render});
  }
  function finishGuide(message = 'You reached your goal.') {
    if (!guide || guide.finished) return;
    guide.finished = true;
    invalidate();
    guide.step = {kind:'complete',message}; guide.answer = ''; guide.awaiting = null;
    guide.nextPrompt = moreHelp;
    showClosing(true);
  }
  function answerClosing(value) {
    const words = value.normalize('NFC').toLowerCase().replaceAll('’',"'").replace(/[,.!?।॥]+/gu,' ').trim().replace(/\s+/g,' ');
    const dismissal = words.replace(/^(?:no|nope|नहीं) /u,'').replace(/ (?:thanks|thank you|धन्यवाद|शुक्रिया)$/u,'');
    if (/^(?:no|nope|thanks|thank you|nothing else|that(?:'s| is) (?:all|it)|i(?:'m| am) (?:all set|done|good|fine)|not (?:now|right now)|(?:जी )?नहीं|धन्यवाद|शुक्रिया|बस|और कुछ नहीं(?: चाहिए)?|बस इतना ही)$/u.test(dismissal)) { end(); return; }
    if (/^(?:yes|yeah|yep|sure|okay|ok|please|हाँ|हां|जी|जी हाँ|जी हां)(?: please| जी)?$/u.test(words)) {
      invalidate();
      guide.nextPrompt = 'What would you like help with?';
      showClosing(true); return;
    }
    begin(value);
  }
  function changeGoal(value) {
    const goal = value.trim().slice(0,400);
    if (!goal) return;
    if (confirmsGoal(goal)) { finishGuide(); return; }
    // Release in-flight work and start a new route from the actual phone screen.
    begin(goal);
  }
  async function handleIntent(text, signal, key) {
    if (confirmsGoal(text)) { finishGuide(); return true; }
    // A plain yes/no to a choice of apps or routes belongs to the planner.
    if (/^(?:no|not yet|नहीं|नहीं अभी नहीं)[\s.!।]*$/iu.test(text.trim())) return false;
    present('Thinking about your question…', button('back','Back to step'), {loading:true});
    try {
      const result = await window.SaathiAPI.post('/guide-intent',{goal:guide.goal,
        language:preferences.language,instruction:(guide.answer || guide.step?.message || '').slice(0,700),
        finalQuestion:!!finalQuestion(guide.step),text:text.slice(0,400)},signal);
      if (!current(signal,key)) return true;
      if (result.intent === 'satisfied') { finishGuide(); return true; }
      if (result.intent === 'redirect' && result.newGoal?.trim()) { changeGoal(result.newGoal); return true; }
    } catch {
      if (!current(signal,key)) return true;
      if (finalQuestion(guide.step)) { restoreStep(); return true; }
    }
    return false;
  }
  function answerClarification(value) {
    if (confirmsGoal(value)) {
      finishGuide(); return;
    }
    guide.clarification = ('Q: ' + tr(guide.step.message).slice(0,Math.max(0,380-value.length))+' / User: '+value).slice(0,400);
    if (guide.reason) {
      guide.reason = 'The user answered the clarification. Revise the route.';
      guide.passId = crypto.randomUUID();
    }
    guide.attempts = []; guide.action = null;
    resetScreen(read());
  }
  function inputPanel(mode) {
    invalidate();
    guide.awaiting = mode;
    guide.phase = 'editing';
    const redirect = mode === 'redirect';
    present(guide.finished ? guide.nextPrompt : redirect ? 'What would you like to do instead?' : mode==='reply' ? guide.step.message : 'What would you like to ask about this step?', '',
      {extra:'<form data-guide-input><label for="saathi-reply">'+escape(tr(redirect?'New goal':mode==='reply'?'Your reply':'Your question'))+'</label><textarea id="saathi-reply" maxlength="400" rows="2" required></textarea><div class="saathi-actions"><button type="submit">'+escape(tr('Send'))+'</button>'+button('back','Back to step')+'</div></form>'});
    const form = card.querySelector('form');
    form.onsubmit = async event => {
      event.preventDefault(); event.stopPropagation();
      const value = form.querySelector('textarea').value.trim(); if (!value) return;
      if (!current(ticket.signal,guide.screenKey)) { inspect(); return; }
      guide.awaiting = null;
      if (guide.finished) { answerClosing(value); return; }
      if (redirect) { changeGoal(value); return; }
      const signal = ticket.signal, key = guide.screenKey;
      form.querySelector('[type=submit]').disabled = true;
      if (await handleIntent(value,signal,key) || !current(signal,key)) return;
      if (mode === 'reply') answerClarification(value);
      else askQuestion(value);
    };
    form.querySelector('textarea').focus();
  }
  function rememberDiscussion(prompt, answer) {
    guide.discussion.push((prompt+' / '+answer).slice(0,670));
    if (guide.discussion.length>4) guide.discussion.shift();
  }
  async function askQuestion(question) {
    const signal = ticket.signal, key = guide.screenKey, instruction = tr(guide.step.message);
    guide.phase = 'question';
    present('Thinking about your question…',button('back','Back to step'), {loading:true});
    try {
      const now = read();
      if (!acceptResponse(signal,key)) return;
      const result = await postScreen('/question',{...requestBody(now),instruction,question,discussion:guide.discussion.slice()},now,signal);
      if (!acceptResponse(signal,key)) return;
      rememberDiscussion(question,result.answer);
      guide.answer = result.answer;
      showStep(true);
    } catch (error) { if (acceptResponse(signal,key)) { guide.failedQuestion = question; reportError(error); } }
  }

  function micLabel() {
    return micStatus === 'on' ? 'Mic on · mute' : micStatus === 'requesting' ? 'Allow microphone' : 'Turn mic on';
  }
  function setMicStatus(state) {
    micStatus = state;
    const pushToTalk = card?.querySelector('[data-guide=voice]');
    if (pushToTalk) pushToTalk.hidden = state === 'on';
    const control = card?.querySelector('[data-guide=mic]');
    if (control) {
      control.textContent = tr(micLabel());
      control.setAttribute('aria-pressed',String(state === 'on'));
    }
  }
  function stopListening() {
    const active = listener;
    listener = null;
    active?.abort();
    setMicStatus('off');
  }
  function restoreStep() {
    if (!guide || guide.pause) return;
    if (guide.finished) { showClosing(); return; }
    if (guide.step) showStep();
    else resetScreen(read());
  }
  function startListening() {
    if (!guide || listener || recording || guide.pause || document.hidden ||
        !preferences.handsFree || read().private) return;
    const session = guide, capture = new AbortController();
    listener = capture;
    setMicStatus('requesting');
    import('./live-input.js').then(({listen}) => {
      if (capture.signal.aborted) return;
      return listen({signal:capture.signal,language:preferences.language,
        ready:() => { if (listener === capture) setMicStatus('on'); },
        snapshot() {
          if (guide !== session || listener !== capture || guide.pause || document.hidden) return;
          const observation = read();
          if (observation.private) { inspect(); return; }
          return {signal:ticket.signal,observation,mode:guide.awaiting,
            script:audible && performance.now() < audible.until ? audible.text : ''};
        },
        async receive(heard,turn) {
          if (listener !== capture || !current(turn.signal,turn.observation.key)) return;
          invalidate();
          const signal = ticket.signal, step = guide.step;
          guide.phase = 'voice';
          try {
            await spokenInput(null,{...turn,signal,step},heard);
          } catch (error) {
            if (current(signal,turn.observation.key)) {
              restoreStep();
              phone.toast(localError(error,'Could not hear a clear goal.'));
            }
          }
        }
      });
    }).catch(error => {
      if (listener !== capture) return;
      stopListening();
      if (error.name !== 'AbortError') phone.toast(localError(error,'The microphone is unavailable. You can still type.'));
    });
  }
  async function spokenInput(bytes,{signal,observation,step,mode},heard) {
    const lang = preferences.language, key = observation.key;
    heard ??= await window.SaathiVoice.goal(bytes,signal,lang);
    if (!current(signal,key)) return;
    const words = heard.text.trim().toLowerCase().replace(/[.!।]+$/u,'');
    const move = /^(?:please )?(?:move|put|place) (?:the |this )?(?:guide card|card|instruction box|guide) (?:to (?:the )?|at (?:the )?)?(left|right|top|bottom|up|down)$/u.exec(words) ||
      /^(?:गाइड|कार्ड|बॉक्स)(?: को)? (ऊपर|नीचे|दाएँ|दाएं|बाएँ|बाएं)(?: की ओर)? (?:करो|करें|रखो|रखें|ले जाओ)$/u.exec(words);
    if (move && heard.kind === 'statement') {
      const box = card.getBoundingClientRect(), bounds = layer.getBoundingClientRect();
      const x = (box.left-bounds.left)/Math.max(1,bounds.width-box.width);
      const y = (box.top-bounds.top)/Math.max(1,bounds.height-box.height);
      const dir = move[1];
      pinCard(['left','बाएँ','बाएं'].includes(dir) ? 0 : ['right','दाएँ','दाएं'].includes(dir) ? 1 : x,
        ['up','top','ऊपर'].includes(dir) ? 0 : ['down','bottom','नीचे'].includes(dir) ? 1 : y);
      restoreStep(); return;
    }
    if (mode === 'redirect') { changeGoal(heard.text); return; }
    const command = heard.kind === 'statement' && window.SaathiVoice.command(heard.text,lang);
    if (guide.finished && !command) { answerClosing(heard.text); return; }
    if (!command && await handleIntent(heard.text,signal,key)) return;
    if (!current(signal,key)) return;
    if (step?.kind === 'clarify' && heard.kind === 'statement' && !command) {
      answerClarification(heard.text); return;
    }
    if (!step && !command) {
      if (heard.kind === 'question') {
        guide.step = {kind:'info',message:'Preparing your guide…',resumePlanning:true};
        await askQuestion(heard.text);
      } else {
        guide.clarification = heard.text.slice(0,400);
        guide.reason = 'Use the visitor’s latest clarification for the current goal.';
        guide.passId = crypto.randomUUID();
        resetScreen(read());
      }
      return;
    }
    if (heard.kind === 'question') { await askQuestion(heard.text); return; }
    // Realtime has already checked hands-free commands against the audio.
    if (!bytes) {
      if (command) {
        restoreStep();
        if ((!guide.finished || ['stop','repeat'].includes(command)) && (step || command === 'stop')) act(command === 'resume' ? 'back' : command);
      } else await askQuestion(heard.text);
      return;
    }
    const reply = await window.SaathiVoice.followup(bytes,{
      language:lang,goal:guide.goal,instruction:tr(step?.message || 'Preparing your guide…').slice(0,300),headings:observation.screen.headings,
      target:observation.screen.controls.find(c=>c.id===step?.targetId)?.label || null,
      confirmed:[...guide.confirmed].slice(-6),discussion:guide.discussion.slice(),
      awaitingClarification:step?.kind === 'clarify' && !guide.answer
    },preferences.readAloud && !preferences.deviceVoice,signal);
    if (!current(signal,key)) return;
    if (guide.finished) {
      restoreStep();
      if (reply.kind === 'command' && reply.command === command && ['stop','repeat'].includes(command)) act(command);
      return;
    }
    if (reply.kind === 'navigation') { changeGoal(reply.text); return; }
    if (reply.kind === 'command' && reply.command && reply.command === command) {
      restoreStep();
      if (reply.command === 'stop' || step) act(reply.command === 'resume' ? 'back' : reply.command);
    } else if (reply.kind === 'answer' && step) {
      guide.answer = reply.answer;
      rememberDiscussion(heard.text,reply.answer);
      showStep(true,reply.audio);
    } else if (reply.kind === 'clarification' && step?.kind === 'clarify') answerClarification(reply.text);
    else restoreStep();
  }

  function recordingPanel(turn, state) {
    if (recording !== turn) return;
    if (!turn.session) updateStartMic(state);
    const message = state === 'requesting' ? 'Allow microphone access to speak.' :
      state === 'recording' ? (turn.session ? 'Listening for your question or command…' : 'Listening for your goal…') : 'Processing your recording…';
    present(message,(state === 'recording' ? button('finish','Finish speaking') : '') + button('cancel','Cancel'), {loading:state === 'finished'});
  }
  function cancelVoice() {
    if (!recording) return;
    if (!recording.session) updateStartMic(null);
    invalidate();
    if (guide) { restoreStep(); startListening(); }
    else { window.SaathiVoice.clear(); layer.hidden = true; }
  }
  async function recordTurn() {
    if (recording || guide?.pause) return;
    if (preferences.readAloud && !preferences.deviceVoice) window.SaathiVoice.activate();
    const observation = guide ? read() : null;
    if (guide && (!guide.step || !current(ticket.signal,guide.screenKey))) { inspect(); return; }
    stopListening();
    invalidate();
    const signal = ticket.signal, session = guide, key = observation?.key;
    const turn = {session, mic:null};
    recording = turn; outline.hidden = true;
    if (guide) guide.phase = 'voice';
    recordingPanel(turn,'requesting');
    try {
      turn.mic = window.SaathiVoice.record({signal,onState:state=>recordingPanel(turn,state)});
      const bytes = await turn.mic.result;
      if (recording !== turn || signal.aborted || (session && !acceptResponse(signal,key))) return;
      recordingPanel(turn,'finished');
      if (session) {
        recording = null;
        await spokenInput(bytes,{signal,observation,step:session.step,mode:session.awaiting});
        return;
      }
      const reply = await window.SaathiVoice.goal(bytes,signal,preferences.language);
      if (recording !== turn || signal.aborted) return;
      recording = null;
      if (phone.ui.view !== 'saathi' || !reply.text || reply.kind === 'unclear') throw Error('Try speaking your goal again or type it below.');
      begin(reply.text);
    } catch (error) {
      if (signal.aborted || (session && !acceptResponse(signal,key))) return;
      recording = null;
      const message = error.name === 'NotAllowedError' ? tr('Microphone access was denied. You can still type.') :
        localError(error, 'The microphone is unavailable. You can still type.');
      if (guide) { restoreStep(); phone.toast(message); }
      else { window.SaathiVoice.clear(); layer.hidden = true; startError = message; typing = true; if (phone.ui.view==='saathi') phone.render(); }
    } finally { if (session && session === guide) startListening(); }
  }
  function resume() {
    window.SaathiVoice.stop();
    const paused = guide.pause, now = read();
    if (now.private || (paused.kind==='signin' && phone.ui.view!==paused.origin)) {
      if (!guide.forcedPosition) cardPosition = 'top';
      present('Guidance is still paused. Return to the original app and leave the private screen before continuing.',
        button('resume',paused.kind==='signin' ? 'Resume' : 'Done'));
      outline.hidden = true; return;
    }
    guide.pause = null;
    if (guide.finished) { showClosing(true); startListening(); return; }
    remember('User resumed after a private step. Check the current screen for progress on the original goal.');
    resetScreen(now);
    startListening();
  }
  function act(action) {
    if (action === 'cancel') { cancelVoice(); return; }
    if (action === 'finish') { recording?.mic?.finish(); return; }
    if (!guide) return;
    if (action === 'stop') { end(); return; }
    if (action === 'more') {
      const options = card.querySelector('#saathi-options');
      options.hidden = !options.hidden;
      const toggle = card.querySelector('[data-guide=more]');
      toggle.setAttribute('aria-expanded',String(!options.hidden));
      toggle.textContent = tr(options.hidden ? 'More' : 'Less');
      if (guide.phase === 'ready' && guide.step) positionHighlight(read());
      return;
    }
    if (action === 'move') {
      guide.forcedPosition = true;
      guide.pin = null; applyCardPosition();
      unanchor();
      cardPosition = cardPosition === 'bottom' ? 'top' : 'bottom';
      card.classList.toggle('saathi-card-top',cardPosition==='top'); return;
    }
    if (action === 'mic' && !guide.pause) {
      preferences.handsFree = !listener;
      savePreferences();
      if (listener) {
        stopListening();
        if (guide.phase === 'voice') { invalidate(); restoreStep(); }
      } else startListening();
      return;
    }
    if (action === 'resume' && guide.pause) { resume(); return; }
    if (!current(ticket.signal,guide.screenKey)) { inspect(); return; }
    switch (action) {
      case 'satisfied': if (finalQuestion(guide.step)) finishGuide(); break;
      case 'redirect': inputPanel('redirect'); break;
      case 'stuck': replan('The user says they are stuck.'); break;
      case 'cloud-voice': case 'repeat':
        if (action === 'cloud-voice') {
          preferences.deviceVoice = false;
          savePreferences();
        }
        if (!preferences.deviceVoice) window.SaathiVoice.activate();
        narration(guide.finished ? closingText() : guide.answer || guide.step?.message,{repeat:true});
        break;
      case 'reply': case 'ask': inputPanel(action); break;
      case 'back':
        invalidate(); guide.answer = ''; guide.awaiting = null;
        if (guide.step?.resumePlanning) resetScreen(read()); else restoreStep();
        break;
      case 'retry':
        if (guide.failedQuestion) {
          const question = guide.failedQuestion; guide.failedQuestion = ''; askQuestion(question);
        } else resetScreen(read());
        break;
      case 'voice': recordTurn(); break;
      case 'typed': {
        const field = guide.observation.screen.controls.find(c => c.role==='TextField' && (c.id===guide.edited || c.states?.includes('focused')));
        if (field) remember('User confirmed they finished typing in '+field.label+'. The value was not observed.');
        resetScreen(read());
        break;
      }
    }
  }
  function captureAction(event) {
    if (!guide || event.target.closest('[data-saathi-overlay]') || guide.finished) return;
    if (guide.pause) { delete guide.pause.target; unanchor(); outline.hidden = true; return; }
    const now = read();
    if (now.private) { inspect(); return; }
    if (recording) cancelVoice();
    if (!guide.step || now.key !== guide.screenKey) return;
    const entry = [...now.targets].find(([,el]) => el===event.target || el.contains(event.target));
    const control = now.screen.controls.find(c => c.id===entry?.[0]);
    if (control && control.role !== 'TextField') {
      guide.action = {from:now.key,label:control.label};
      remember('Observed tap on '+control.label+' on '+(now.screen.headings[0] || now.screen.surface)+'.');
      resetScreen(now);
    }
  }
  function init(c) {
    phone = c;
    layer = document.createElement('div');
    layer.className = 'saathi-layer'; layer.dataset.saathiOverlay = ''; layer.hidden = true;
    layer.innerHTML = '<div class="saathi-outline" hidden></div><div class="saathi-loader" hidden aria-hidden="true"></div><i class="saathi-tip" aria-hidden="true"></i><aside class="saathi-card" aria-label="Saathi guide"></aside>';
    outline = layer.firstElementChild; card = layer.lastElementChild;
    c.el.screen.appendChild(layer);
    let drag = null, movedAt = -Infinity;
    card.addEventListener('pointerdown',event => {
      if (!guide || event.button !== 0 || !event.target.closest('.saathi-card-head') ||
          event.target.closest('button:not([data-guide=move])')) return;
      const box = card.getBoundingClientRect(), bounds = layer.getBoundingClientRect();
      drag = {id:event.pointerId,x:event.clientX,y:event.clientY,left:box.left-bounds.left,top:box.top-bounds.top,active:false};
      event.target.setPointerCapture(event.pointerId);
    });
    card.addEventListener('pointermove',event => {
      if (!guide || drag?.id !== event.pointerId || !(event.buttons & 1)) return;
      const dx = event.clientX-drag.x, dy = event.clientY-drag.y;
      if (!drag.active && Math.hypot(dx,dy)<4) return;
      drag.active = true;
      card.setPointerCapture(event.pointerId);
      card.classList.add('saathi-pinned');
      pinCard((drag.left+dx)/Math.max(1,layer.clientWidth-card.offsetWidth),(drag.top+dy)/Math.max(1,layer.clientHeight-card.offsetHeight));
    });
    for (const type of ['pointerup','pointercancel']) card.addEventListener(type,event=>{
      if (drag?.id !== event.pointerId) return;
      if (drag.active) movedAt = performance.now();
      drag = null;
    });
    card.addEventListener('keydown',event => {
      if (!guide || !event.target.closest('[data-guide=move]') || !['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(event.key)) return;
      event.preventDefault();
      const c = card.getBoundingClientRect(), b = layer.getBoundingClientRect();
      pinCard((c.left-b.left+({ArrowLeft:-20,ArrowRight:20}[event.key] || 0))/Math.max(1,b.width-c.width),
        (c.top-b.top+({ArrowUp:-20,ArrowDown:20}[event.key] || 0))/Math.max(1,b.height-c.height));
    });
    card.onclick = event => {
      event.stopPropagation();
      const el = event.target.closest('[data-guide]');
      if (el && !(el.dataset.guide === 'move' && performance.now()-movedAt<300)) act(el.dataset.guide);
    };
    card.addEventListener('pointerdown',event=>{
      if (event.target.closest('button')) event.preventDefault();
    });
    // Keep simulator gesture recognizers out of the card's text fields and buttons.
    for (const type of ['pointerdown','pointerup','touchstart','touchend','keydown','input','change']) {
      card.addEventListener(type,event=>event.stopPropagation());
    }
    c.el.screen.addEventListener('click',captureAction,true);
    c.el.screen.addEventListener('input',event=>{
      if (!guide || guide.finished || guide.pause || !guide.step || event.target.closest('[data-saathi-overlay]')) return;
      const now = read();
      if (now.private || now.key !== guide.screenKey) { inspect(); return; }
      const field = now.screen.controls.find(control => control.role==='TextField' && now.targets.get(control.id)===event.target);
      if (!field || guide.edited === field.id) return;
      guide.edited = field.id;
      remember('Observed editing in '+field.label+'. The value and whether entry is finished are unknown.');
      if (guide.phase !== 'preparingAudio') showStep();
    },true);
    c.el.screen.addEventListener('scroll',event=>{
      if (!guide || guide.pause || event.target.closest?.('[data-saathi-overlay]') || guide.step?.kind!=='scroll') return;
      if (read().private) { inspect(); return; }
      guide.action = {from:guide.screenKey,label:guide.step.gesture};
      remember('A manual scroll was observed after the suggested '+guide.step.gesture+'.');
      resetScreen(read());
    },true);
    window.addEventListener('pagehide',end);
    document.addEventListener('visibilitychange',()=>{
      if (document.hidden) {
        stopListening();
        window.SaathiVoice.stop();
        if (recording) cancelVoice();
        if (guide?.finished && !guide.pause) {
          const pending = guide.phase === 'preparingAudio';
          invalidate();
          if (pending) guide.phase = 'resumeClosing';
          else if (guide.phase === 'voice') showClosing();
        } else if (guide && !guide.pause) {
          invalidate(); guide.screenKey = null; outline.hidden=true;
        }
      } else {
        inspect();
        if (guide?.phase === 'resumeClosing') showClosing(true);
        startListening();
      }
    });
  }
  window.NG.register('saathi',{
    title:'Saathi', app:true, init, render:appView, mount:mountApp,
    back(c) {
      if (choosingLanguage && preferences.languageChosen) { choosingLanguage = false; c.render(); return true; }
      // Overview keeps its entry activity on the stack. Resuming this same task
      // must return to its caller in one Back press.
      while (c.ui.history.at(-1)?.view === 'saathi') c.ui.history.pop();
      return false;
    },
    unmount() { if (recording && !recording.session) cancelVoice(); }
  });
})();
