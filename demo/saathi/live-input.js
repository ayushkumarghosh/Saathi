// Realtime detects turn boundaries. A boundary alone may be speaker echo.
// Only a verified human utterance is delivered to the guide.
export async function listen({signal,language,ready,snapshot,receive}) {
  const pc = new RTCPeerConnection();
  const channel = pc.createDataChannel('oai-events');
  const turns = new Map();
  let stream, sequence = 0, delivered = 0, rejectSession;
  const closed = new Promise((_, reject) => { rejectSession = reject; });
  const fail = () => rejectSession(new Error('Live microphone connection ended.'));
  const cancel = () => rejectSession(new DOMException('Cancelled','AbortError'));
  const deadline = setTimeout(fail,30000);
  const send = (type,fields) => channel.send(JSON.stringify({type,...fields}));
  function remove(id) {
    clearTimeout(turns.get(id)?.timer);
    turns.delete(id);
    if (channel.readyState === 'open') send('conversation.item.delete',{item_id:id});
  }
  function interpret(id, turn, verify) {
    const instructions = "Transcribe only the human speaker's words. The reference is the app's own narration. Exclude its echo. For echo alone, silence or unclear speech, return unclear and empty text. Preserve corrections and negations. Preserve Hindi in Devanagari. Do not answer the user.";
    const name = 'receive_guide_turn';
    send('response.create',{response:{conversation:'none', metadata:{item:id},output_modalities:['text'],
      instructions:instructions + (verify ? ' Verify that the person actually issued a command. Return unclear for hypothetical or negated commands.' : ''),
      input:[{type:'message',role:'user',content:[{type:'input_text',text:'App narration reference: '+turn.script}]},{type:'item_reference',id}],
      max_output_tokens:500,tools:[{type:'function',name,parameters:{type:'object',properties:{
        kind:{type:'string',enum:['statement','question','unclear']},text:{type:'string'}},required:['kind','text']}}],
      tool_choice:{type:'function',name}}});
  }
  function event(e) {
    if (signal.aborted) return;
    const id = e.item_id;
    if (e.type === 'session.created') { clearTimeout(deadline); ready(); }
    if (e.type === 'input_audio_buffer.speech_started') {
      const state = snapshot();
      if (state) turns.set(id,{state,script:state.script,order:++sequence});
    }
    if (e.type === 'input_audio_buffer.committed') {
      const turn = turns.get(id);
      if (!turn || turn.state.signal.aborted) { remove(id); return; }
      const line = snapshot()?.script;
      if (line && line !== turn.script) turn.script = [turn.script,line].filter(Boolean).join('\n');
      turn.timer = setTimeout(() => remove(id),25000);
      interpret(id,turn,false);
    }
    if (e.type === 'response.done') {
      const response = e.response, item = response?.metadata?.item, turn = turns.get(item);
      if (!turn) return;
      // Realtime may emit a commentary message alongside the tool call.
      const calls = response.output?.filter(part => part.type === 'function_call') || [];
      const call = calls[0];
      let heard;
      if (response.status === 'completed' && calls.length === 1 && call.name === 'receive_guide_turn') {
        try { heard = JSON.parse(call.arguments); } catch {}
      }
      const words = typeof heard?.text === 'string' ? heard.text.trim().slice(0,400) : '';
      if (!['question','statement'].includes(heard?.kind) || !words || turn.state.signal.aborted ||
          turn.order <= delivered || echoes(words,turn.script)) { remove(item); return; }
      const command = heard.kind === 'statement' && window.SaathiVoice.command(words,language);
      if (command && !turn.command) { turn.command = command; interpret(item,turn,true); return; }
      remove(item);
      if (turn.command && turn.command !== command) return;
      delivered = turn.order;
      receive({kind:heard.kind,text:words},turn.state);
    }
    if (e.type === 'error' && e.error?.code !== 'item_not_found') fail();
  }
  signal.addEventListener('abort',cancel,{once:true});
  channel.onmessage = msg => { try { event(JSON.parse(msg.data)); } catch { fail(); } };
  channel.onclose = fail;
  pc.onconnectionstatechange = () => { if (pc.connectionState === 'failed') fail(); };
  async function connect() {
    signal.throwIfAborted();
    const media = await navigator.mediaDevices.getUserMedia({audio:{channelCount:1,echoCancellation:true,noiseSuppression:true}});
    if (pc.signalingState === 'closed' || signal.aborted) { media.getTracks().forEach(t=>t.stop()); return; }
    stream = media;
    for (const track of stream.getAudioTracks()) {
      track.onended = fail;
      pc.addTrack(track,stream);
    }
    await pc.setLocalDescription(await pc.createOffer());
    const answer = await window.SaathiAPI.post('/realtime-call',{sdp:pc.localDescription.sdp,language},signal);
    await pc.setRemoteDescription({type:'answer',sdp:answer.sdp});
    return closed;
  }
  try { await Promise.race([closed,connect()]); }
  finally {
    clearTimeout(deadline);
    for (const turn of turns.values()) clearTimeout(turn.timer);
    signal.removeEventListener('abort',cancel);
    channel.onmessage = channel.onclose = null;
    stream?.getTracks().forEach(track=>track.stop());
    channel.close(); pc.close();
  }
}

function echoes(text, script) {
  const normalize = value => value.normalize('NFC').toLowerCase().replace(/[^\p{L}\p{M}\p{N}]+/gu,' ').trim();
  const words = normalize(text), line = normalize(script);
  return !!line && !!words && (words === line || (words.includes(' ') && (' '+line+' ').includes(' '+words+' ')));
}
