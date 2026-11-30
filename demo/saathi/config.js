(() => {
  const production = 'https://saathi-demo-api.vercel.app';
  let base = production;
  if (['localhost', '127.0.0.1', '[::1]'].includes(location.hostname)) {
    // The landing page embeds the simulator in a same-origin frame.
    let port = new URLSearchParams(location.search).get('apiPort');
    try {
      if (!port && parent.location.origin === location.origin) {
        port = new URLSearchParams(parent.location.search).get('apiPort');
      }
    } catch { /* A cross-origin embed cannot configure the local API. */ }
    try {
      const override = /^\d{1,5}$/.test(port) && Number(port) > 0 && Number(port) <= 65535
        ? new URL('http://127.0.0.1:' + port)
        : new URL(localStorage.getItem('saathi.localApi'));
      if (['http:', 'https:'].includes(override.protocol) &&
          ['localhost', '127.0.0.1', '[::1]'].includes(override.hostname)) base = override.origin;
    } catch { /* Default to production when no local override is set. */ }
  }
  const url = path => new URL(path, base).href;
  async function post(path, body, signal) {
    const response = await fetch(url(path), {
      method: 'POST', credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer',
      headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body),
      signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(90000)]) : AbortSignal.timeout(90000)
    });
    if (!response.ok) throw new Error('Saathi could not reach the guide service. Please retry.');
    return response.json();
  }
  window.SaathiAPI = Object.freeze({url, post});
})();

// Simulator control names stay in the language shown on the phone. Only
// Saathi's own labels and local messages pass through this catalog.
(() => {
  const hindi = new Map(Object.entries({
    'Saathi': 'साथी',
    'Saathi guide': 'साथी गाइड',
    'Move': 'जगह बदलें',
    'Drag the header or use the arrow keys to move the card': 'कार्ड खिसकाने के लिए उसका ऊपरी हिस्सा खींचें या तीर वाली कुंजियाँ दबाएँ',
    'Hands-free microphone during guide': 'गाइड के दौरान बिना बटन दबाए बोलें',
    'Mic on · mute': 'माइक चालू · म्यूट करें',
    'Turn mic on': 'माइक चालू करें',
    'Allow microphone': 'माइक की अनुमति दें',
    'Listening…': 'साथी सुन रहा है…',
    'Change goal': 'लक्ष्य बदलें',
    'New goal': 'नया लक्ष्य',
    'What would you like to do instead?': 'अब आप क्या करना चाहेंगे?',
    'Yes, that worked': 'हाँ, मेरा काम हो गया',
    'Stop': 'रोकें',
    'Resume': 'जारी रखें',
    'Done': 'हो गया',
    'Back to step': 'चरण पर लौटें',
    'Reply': 'जवाब दें',
    'Your reply': 'आपका जवाब',
    'Your question': 'आपका सवाल',
    'Send': 'भेजें',
    'Ask': 'सवाल पूछें',
    'Speak': 'बोलें',
    'Repeat': 'दोहराएँ',
    'Listen': 'सुनें',
    'Play audio': 'आवाज़ चलाएँ',
    'Use AI voice': 'एआई की आवाज़ इस्तेमाल करें',
    'Device narration is unavailable for this language.': 'इस भाषा के लिए फ़ोन की आवाज़ उपलब्ध नहीं है।',
    'Audio could not play.': 'आवाज़ नहीं चल पाई।',
    'I’m stuck': 'मुझे मदद चाहिए',
    'Finished typing': 'लिख लिया',
    'Retry': 'फिर कोशिश करें',
    'Finish speaking': 'बोलना पूरा हुआ',
    'Cancel': 'रद्द करें',
    'More': 'और', 'Less': 'कम',
    'Preparing your guide…': 'साथी आपके लिए रास्ता ढूँढ रहा है…',
    'Reading this screen…': 'साथी स्क्रीन पढ़ रहा है…',
    'Preparing narration…': 'आवाज़ तैयार हो रही है…',
    'Thinking about your question…': 'साथी आपके सवाल का जवाब ढूँढ रहा है…',
    'Guidance paused.': 'गाइड रुकी हुई है।',
    'Guidance is paused for privacy. Leave this screen, then tap Done.': 'आपकी गोपनीयता के लिए गाइड रुक गई है। इस स्क्रीन से बाहर आएँ, फिर “हो गया” पर टैप करें।',
    'Guidance is still paused. Return to the original app and leave the private screen before continuing.': 'गाइड अभी रुकी हुई है। निजी स्क्रीन से बाहर आएँ और उसी ऐप पर लौटें जहाँ गाइड रुकी थी।',
    'Return to this app and tap Resume when you are ready.': 'जब आप तैयार हों, इस ऐप पर लौटें और “जारी रखें” पर टैप करें।',
    'Have you reached your goal?': 'क्या आपका काम हो गया?',
    'Did you reach the result you wanted?': 'क्या आपको वह नतीजा मिला जो आप चाहते थे?',
    'You reached your goal.': 'आपका काम हो गया।',
    'Can I help with anything else?': 'क्या मैं किसी और काम में आपकी मदद करूँ?',
    'What would you like help with?': 'आपको किस काम में मदद चाहिए?',
    'What happened when you tried the last step?': 'जब आपने पिछला चरण आज़माया तो क्या हुआ?',
    'What would you like to ask about this step?': 'इस चरण के बारे में आप क्या पूछना चाहते हैं?',
    'Guidance is unavailable. Please try again.': 'अभी गाइड उपलब्ध नहीं है। फिर कोशिश करें।',
    'Saathi could not reach the guide service. Please retry.': 'साथी गाइड सेवा से जुड़ नहीं पाया। फिर कोशिश करें।',
    'Saathi could not prepare a route.': 'साथी इस काम के लिए रास्ता नहीं ढूँढ पाया। फिर कोशिश करें।',
    'Saathi could not read this instruction.': 'साथी यह निर्देश पढ़ नहीं पाया। फिर कोशिश करें।',
    'Allow microphone access to speak.': 'बोलने के लिए माइक्रोफ़ोन की अनुमति दें।',
    'Listening for your goal…': 'बताइए, आप क्या करना चाहते हैं…',
    'Listening for your question or command…': 'साथी सुन रहा है। अपना सवाल पूछें या निर्देश दें…',
    'Processing your recording…': 'साथी आपकी बात समझ रहा है…',
    'Try speaking your goal again or type it below.': 'अपना लक्ष्य फिर से बोलें या नीचे लिखें।',
    'Could not hear a clear goal.': 'आपकी बात साफ़ सुनाई नहीं दी। अपना लक्ष्य फिर से बोलें या लिखें।',
    'No clear speech was recorded. Try again or type your message.': 'आपकी आवाज़ साफ़ रिकॉर्ड नहीं हुई। फिर से बोलें या अपना संदेश लिखें।',
    'Microphone access was denied. You can still type.': 'माइक्रोफ़ोन की अनुमति नहीं मिली। आप लिखकर भी गाइड इस्तेमाल कर सकते हैं।',
    'The microphone is unavailable. You can still type.': 'माइक्रोफ़ोन उपलब्ध नहीं है। आप लिखकर भी गाइड इस्तेमाल कर सकते हैं।',
    'Microphone unavailable here. Type your goal instead.': 'यहाँ माइक्रोफ़ोन उपलब्ध नहीं है। अपना लक्ष्य लिखें।',
    'This browser cannot record a voice turn. Type your goal instead.': 'यह ब्राउज़र आपकी आवाज़ रिकॉर्ड नहीं कर सकता। अपना लक्ष्य लिखें।',
    'Voice service unavailable. Try again or type your message.': 'अभी आवाज़ की सेवा उपलब्ध नहीं है। फिर कोशिश करें या अपना संदेश लिखें।',
    'Try repeat, back to step, I’m stuck, or stop.': 'आप कह सकते हैं “दोहराओ”, “चरण पर वापस जाएँ”, “मैं अटक गया हूँ” या “गाइड रोकें”।',
    'tap': 'टैप करें',
    'swipe up': 'ऊपर स्वाइप करें',
    'swipe down': 'नीचे स्वाइप करें',
    'swipe left': 'बाएँ स्वाइप करें',
    'swipe right': 'दाएँ स्वाइप करें'
  }));
  window.SaathiStrings = Object.freeze({
    translate: (text, language) => language === 'hi' ? hindi.get(text) ?? text : text
  });
})();
