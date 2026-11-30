// Browser-side peer for the local signaling fixture. No model or network credentials are needed.
module.exports = async function answerOffer(sdp) {
  const peer = new RTCPeerConnection();
  peer.ondatachannel = ({channel}) => {
    channel.onopen = () => channel.send(JSON.stringify({type:'session.created'}));
    const send = e => channel.send(JSON.stringify(e));
    const layer = document.querySelector('.saathi-layer');
    let serial = 0;
    layer.utterance = () => {
      const id = String(++serial);
      send({type:'input_audio_buffer.speech_started',item_id:id});
      send({type:'input_audio_buffer.committed',item_id:id});
    };
    channel.onmessage = ({data}) => {
      const e = JSON.parse(data);
      if (e.type !== 'response.create') return;
      const id = e.response.metadata.item, text = layer.transcripts[Number(id)-1];
      const echo = id === '2';
      if (echo && !e.response.input[0].content[0].text.includes('Continue in Clock')) throw Error('Missing playback reference');
      send({type:'response.done',response:{status:'completed',metadata:{item:id},output:[{type:'message',phase:'commentary'},{
        type:'function_call',name:'receive_guide_turn',arguments:JSON.stringify({kind:text.endsWith('?') ? 'question' : 'statement',text})
      }]}});
    };
    channel.onclose = () => peer.close();
  };
  await peer.setRemoteDescription({type:'offer',sdp});
  await peer.setLocalDescription(await peer.createAnswer());
  if (peer.iceGatheringState !== 'complete') await new Promise(resolve => {
    peer.onicegatheringstatechange = () => { if (peer.iceGatheringState === 'complete') resolve(); };
  });
  return {sdp:peer.localDescription.sdp};
};
