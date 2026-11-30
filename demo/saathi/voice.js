/* Push-to-talk sends individual utterances as 16 kHz signed little-endian mono;
   the Realtime narration it returns is 24 kHz signed little-endian mono. */
(() => {
  'use strict';
  const inputRate = 16000, outputRate = 24000, maxSeconds = 30;
  const speechLanguage = value => value === 'hi' ? 'hi' : 'en';
  const aborted = () => new DOMException('Voice turn cancelled.', 'AbortError');
  let recording = null, playback = null, lastClip = null, speaker = null;

  // AudioWorklet batches the input render quanta, keeping all network and UI
  // work off the audio thread. A silent output keeps the graph running.
  function installProcessor() {
    class Capture extends AudioWorkletProcessor {
      constructor() { super(); this.block = new Float32Array(1024); this.used = 0; }
      process(inputs) {
        const samples = inputs[0]?.[0];
        if (!samples) return true;
        for (let at = 0; at < samples.length;) {
          const n = Math.min(this.block.length - this.used, samples.length - at);
          this.block.set(samples.subarray(at, at + n), this.used);
          this.used += n; at += n;
          if (this.used === this.block.length) {
            this.port.postMessage(this.block, [this.block.buffer]);
            this.block = new Float32Array(1024); this.used = 0;
          }
        }
        return true;
      }
    }
    registerProcessor('saathi-capture', Capture);
  }

  // Box-average downsampling also handles device rates of 44.1 or 48 kHz.
  function pcm16(chunks, count, rate) {
    const samples = new Float32Array(count);
    let offset = 0;
    for (const chunk of chunks) { samples.set(chunk, offset); offset += chunk.length; }
    const length = Math.min(maxSeconds * inputRate, Math.floor(count * inputRate / rate));
    const bytes = new Uint8Array(length * 2), view = new DataView(bytes.buffer);
    for (let i = 0; i < length; i++) {
      const from = Math.floor(i * rate / inputRate);
      const to = Math.min(count, Math.max(from + 1, Math.floor((i + 1) * rate / inputRate)));
      let value = 0;
      for (let j = from; j < to; j++) value += samples[j];
      const sample = Math.max(-1, Math.min(1, value / (to - from)));
      view.setInt16(i * 2, Math.round(sample * (sample < 0 ? 32768 : 32767)), true);
    }
    return bytes;
  }

  function record({signal, onState = () => {}} = {}) {
    recording?.cancel();
    stop();
    let stream, context, source, node, timer, objectUrl, ended = false;
    let count = 0, voiced = 0, quiet = 0;
    const chunks = [];
    let resolve, reject;
    const result = new Promise((yes, no) => { resolve = yes; reject = no; });
    const hidden = () => { if (document.hidden) cancel(); };
    function end(error) {
      if (ended) return;
      ended = true;
      clearTimeout(timer);
      signal?.removeEventListener('abort', cancel);
      document.removeEventListener('visibilitychange', hidden);
      removeEventListener('pagehide', cancel);
      stream?.getTracks().forEach(track => track.stop());
      source?.disconnect(); node?.disconnect(); node?.port.close();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
      if (context && context.state !== 'closed') context.close().catch(() => {});
      if (recording === turn) recording = null;
      if (!error && (!context || voiced < context.sampleRate * .06 || count < context.sampleRate * .2)) {
        error = new Error('No clear speech was recorded. Try again or type your message.');
      }
      if (error) reject(error); else resolve(pcm16(chunks, count, context.sampleRate));
      chunks.length = 0;
      onState('finished');
    }
    const cancel = () => end(aborted()), finish = () => end();
    const turn = {result, finish, cancel};
    recording = turn;
    if (signal?.aborted) { cancel(); return turn; }
    signal?.addEventListener('abort', cancel, {once:true});
    document.addEventListener('visibilitychange', hidden);
    addEventListener('pagehide', cancel, {once:true});
    onState('requesting');
    (async () => {
      if (!navigator.mediaDevices?.getUserMedia) throw new Error('Microphone unavailable here. Type your goal instead.');
      // Resume while the user's button press is still active.
      context = new AudioContext();
      const ready = context.resume();
      ready.catch(() => {});
      const media = await navigator.mediaDevices.getUserMedia({
        audio:{channelCount:1, echoCancellation:true, noiseSuppression:true}, video:false
      });
      if (ended) { media.getTracks().forEach(track => track.stop()); return; }
      stream = media;
      if (!context.audioWorklet) throw new Error('This browser cannot record a voice turn. Type your goal instead.');
      objectUrl = URL.createObjectURL(new Blob(['(' + installProcessor.toString() + ')()'], {type:'application/javascript'}));
      await Promise.all([context.audioWorklet.addModule(objectUrl), ready]);
      if (ended) return;
      source = context.createMediaStreamSource(stream);
      node = new AudioWorkletNode(context, 'saathi-capture', {channelCount:1, channelCountMode:'explicit'});
      node.port.onmessage = ({data}) => {
        if (ended) return;
        const limit = Math.floor(context.sampleRate * maxSeconds);
        const block = data.subarray(0, Math.min(data.length, limit - count));
        chunks.push(block); count += block.length;
        let volume = 0;
        for (const value of block) volume += Math.abs(value);
        const loud = volume > block.length * (100 / 32768);
        if (loud) { voiced += block.length; quiet = 0; }
        else quiet += block.length;
        if (count >= limit || (voiced >= context.sampleRate * .06 && quiet > context.sampleRate * 1.5)) finish();
      };
      stream.getAudioTracks()[0]?.addEventListener('ended', () => end(new Error('The microphone disconnected.')), {once:true});
      source.connect(node); node.connect(context.destination);
      timer = setTimeout(finish, maxSeconds * 1000);
      onState('recording');
    })().catch(error => end(error));
    return turn;
  }

  async function binaryRequest(path, data, type, signal) {
    const timed = AbortSignal.timeout(90000);
    const response = await fetch(window.SaathiAPI.url(path), {
      method:'POST', headers:{'Content-Type':type}, body:data,
      cache:'no-store', credentials:'omit', referrerPolicy:'no-referrer',
      signal:signal ? AbortSignal.any([timed, signal]) : timed
    });
    if (!response.ok) throw new Error('Voice service unavailable. Try again or type your message.');
    return response;
  }
  async function goal(bytes, signal, language = 'en') {
    const path = speechLanguage(language) === 'hi' ? '/voice-turn?language=hi' : '/voice-turn';
    const response = await binaryRequest(path, bytes, 'application/octet-stream', signal);
    const reply = await response.json();
    if (!['question','statement'].includes(reply.kind) || !reply.text?.trim()) throw new Error('Could not hear a clear goal.');
    return reply;
  }
  function base64(bytes) {
    const parts = [];
    for (let i = 0; i < bytes.length; i += 8192) parts.push(String.fromCharCode(...bytes.subarray(i, i + 8192)));
    return btoa(parts.join(''));
  }
  const commands = new Map(Object.entries({
    stop:['stop','stop guide','stop the guide','end guide','end the guide'],
    repeat:['repeat','repeat that','repeat the step','say that again'],
    stuck:["i'm stuck",'i am stuck','stuck'],
    resume:['resume','resume guide','back to step','continue the guide']
  }).flatMap(([key, phrases]) => phrases.map(phrase => [phrase, key])));
  const hindiCommands = new Map(Object.entries({
    repeat:['दोहराएँ','दोहराएं','दोहराओ','फिर से बताइए','फिर से बताएं','फिर से बताओ','दोबारा बताइए','दोबारा बताएं','फिर से कहें','यह चरण दोहराएँ'],
    stop:['बंद करो','बंद करें','गाइड बंद करें','गाइड बंद करो','गाइड रोको','गाइड रोकें','मार्गदर्शन बंद करें','मार्गदर्शन रोकें'],
    stuck:['मैं अटक गया हूँ','मैं अटक गई हूँ','मैं अटक गया हूं','मैं अटक गई हूं','मैं फँस गया हूँ','मैं फँस गई हूँ'],
    resume:['चरण पर वापस जाएँ','चरण पर वापस जाएं','चरण पर वापस जाओ','निर्देश पर वापस जाएँ','वापस चरण पर जाएँ','वापस चलें','मार्गदर्शन जारी रखें','गाइड जारी रखें']
  }).flatMap(([key, phrases]) => phrases.map(phrase => [phrase.normalize('NFC'), key])));
  function command(text, language = 'en') {
    if (typeof text !== 'string') return null;
    let words = text.normalize('NFC').toLowerCase().replaceAll('’', "'").trim().replace(/\s+/g,' ')
      .replace(/[.!?।॥]+$/, '').replace(/^saathi, /, '').replace(/^please /, '').replace(/ please$/, '').trim();
    if (language === 'hi') words = words.replace(/^साथी, /, '').replace(/^कृपया /, '').trim();
    return commands.get(words) || (language === 'hi' && hindiCommands.get(words)) || null;
  }
  async function followup(bytes, step, speak, signal, language = step.language) {
    const lang = speechLanguage(language);
    const reply = await window.SaathiAPI.post('/guide-voice', {step:{...step, language:lang}, speak, audio:base64(bytes)}, signal);
    // The server separately verifies command candidates against the original
    // audio. Do not interpret a question or an explanatory answer as a command.
    if (reply.kind !== 'command') return reply;
    const verified = command(reply.text, lang);
    const agrees = reply.command === verified || (lang === 'en' && !('command' in reply));
    return {...reply, command:agrees ? verified : null};
  }

  function stop() { playback?.abort(); playback = null; }
  function outputContext() {
    if (!speaker || speaker.state === 'closed') speaker = new AudioContext();
    return speaker;
  }
  // Unlock the output during the visitor's tap. Some browsers reject a new
  // context first created after both the model and the speech request finish.
  function activate() {
    try { outputContext().resume().catch(() => {}); } catch { /* Device speech is still available. */ }
  }
  function clear() {
    stop(); lastClip = null;
    speaker?.close().catch(() => {}); speaker = null;
  }
  async function duringPlayback(signal, work, onStart) {
    stop();
    const controller = new AbortController();
    playback = controller;
    const combined = signal ? AbortSignal.any([signal, controller.signal]) : controller.signal;
    // A blocked audio context or a stalled speech engine must still leave a
    // readable instruction. Cancel that clip so it cannot play later.
    let announced = false, played = false, timedOut = false;
    const reveal = () => {
      if (announced || combined.aborted) return;
      announced = true;
      clearTimeout(deadline);
      onStart?.();
    };
    const started = () => { played = true; reveal(); };
    const deadline = setTimeout(() => { timedOut = true; reveal(); controller.abort(); }, 25000);
    try {
      combined.throwIfAborted();
      await work(combined, started);
      return played;
    } catch (error) {
      if (!timedOut) throw error;
      return false;
    } finally {
      reveal();
      clearTimeout(deadline);
      if (playback === controller) playback = null;
    }
  }
  async function speakOnDevice(text, language, signal, current, started) {
    const synth = window.speechSynthesis;
    if (!synth || !current()) return;
    // Some browsers populate the voice list asynchronously on first use.
    if (!synth.getVoices().length && synth.addEventListener && !signal.aborted) {
      await new Promise(resolve => {
        function finish() {
          clearTimeout(timer);
          synth.removeEventListener('voiceschanged',finish);
          signal.removeEventListener('abort',finish);
          resolve();
        }
        const timer = setTimeout(finish,600);
        synth.addEventListener('voiceschanged',finish,{once:true});
        signal.addEventListener('abort',finish,{once:true});
      });
      signal.throwIfAborted();
    }
    const voice = synth.getVoices().find(v => v.localService && v.lang.toLowerCase().split(/[-_]/)[0] === language);
    if (!voice || !current()) return;
    return new Promise((resolve, reject) => {
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = voice.lang; utterance.voice = voice;
      const cleanup = () => signal.removeEventListener('abort', cancel);
      const cancel = () => { cleanup(); synth.cancel(); reject(aborted()); };
      utterance.onstart = () => { if (current()) started(); else cancel(); };
      utterance.onend = () => { cleanup(); resolve(); };
      utterance.onerror = () => { cleanup(); resolve(); };
      signal.addEventListener('abort', cancel, {once:true});
      if (signal.aborted) cancel(); else synth.speak(utterance);
    });
  }
  async function output(bytes, signal, current, started) {
    if (!bytes.length || bytes.length % 2) throw new Error('Invalid narration audio.');
    signal.throwIfAborted();
    if (!current()) return;
    const context = outputContext();
    const src = context.createBufferSource();
    let rejectPlayback;
    const cancelled = new Promise((_, reject) => { rejectPlayback = reject; });
    const cancel = () => { try { src.stop(); } catch {} rejectPlayback(aborted()); };
    signal.addEventListener('abort', cancel, {once:true});
    try {
      const samples = bytes.byteLength / 2;
      const buffer = context.createBuffer(1, samples, outputRate);
      const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength), channel = buffer.getChannelData(0);
      for (let i = 0; i < samples; i++) channel[i] = view.getInt16(i * 2, true) / 32768;
      src.buffer = buffer; src.connect(context.destination);
      await Promise.race([context.resume(), cancelled]); signal.throwIfAborted();
      if (!current()) return;
      const finished = new Promise(resolve => { src.onended = resolve; });
      src.start();
      started();
      await Promise.race([finished, cancelled]);
    } finally {
      signal.removeEventListener('abort', cancel);
      src.disconnect();
    }
  }
  function play(encoded, signal, current = () => true, onStart) {
    return duringPlayback(signal, (active, started) => output(Uint8Array.from(atob(encoded), c => c.charCodeAt(0)), active, current, started), onStart);
  }
  function narrate(text, {device = false, signal, privateStep = false, current = () => true, repeat = false, onStart, language = 'en'} = {}) {
    const lang = speechLanguage(language);
    return duringPlayback(signal, async (active, started) => {
      if (!current() || !text || text.length > 700) return;
      if (!device && !privateStep) {
        try {
          if (!repeat || lastClip?.text !== text || lastClip.language !== lang) {
            const response = await binaryRequest('/speech', JSON.stringify({text, language:lang}), 'application/json', active);
            const pcm = new Uint8Array(await response.arrayBuffer());
            active.throwIfAborted();
            if (!current()) return;
            lastClip = {text, language:lang, pcm};
          }
          await output(lastClip.pcm, active, current, started);
          return;
        } catch (error) { if (active.aborted || error.name === 'AbortError') throw error; }
      }
      await speakOnDevice(text, lang, active, current, started);
    }, onStart);
  }
  window.SaathiVoice = {record, goal, followup, narrate, play, activate, stop, clear, command};
})();
