// Render inside the simulator document. The parent page and browser never
// enter the capture, and the guide can continue if rendering is unavailable.
const textOnlyViews = new Set([
  'recents', 'lock', 'chrome', 'camera', 'photos', 'contacts', 'phone', 'gmail',
  'messenger', 'hangouts', 'keep', 'calendar', 'maps', 'drive', 'files', 'documents'
]);
const fields = 'textarea,input:not([type=button]):not([type=range]):not([type=checkbox]):not([type=radio]),[contenteditable]:not([contenteditable=false])';
const mask = [
  fields, 'select', '[data-sensitive]', '[class*="-summary"]', '[class*="-value"]',
  '.ngh-widget', '.ngck-label', '.ngck-labels', '[class*="notification-row"]',
  '#status-bar > *', '.saathi-welcome p'
].join(',');
const omit = '[data-saathi-overlay],.ngnt-hun,.ngtoast-layer,.ng-motion-ghost,.ng-overlay-ghost,.html2canvas-container';

function eligible(phone) {
  const screen = phone.el.screen;
  if (document.hidden || textOnlyViews.has(phone.ui.view) || (phone.ui.view === 'home' && phone.ui.home?.overview) ||
      window.NG.split?.active(phone) || window.NG.ime?.open() || screen.querySelector('.ngsh,.ngrc,iframe,video,canvas')) return false;
  for (const field of screen.querySelectorAll(fields)) {
    if (field.closest('[data-saathi-overlay]') || !field.getClientRects().length) continue;
    if (field.type === 'password' || (field.isContentEditable ? field.textContent : field.value)?.trim()) return false;
  }
  return true;
}

function positions(observation, screen) {
  const frame = screen.getBoundingClientRect();
  const badges = [];
  for (const [id, target] of observation.targets) {
    const box = window.SaathiReader.geometry(target, screen);
    if (box) badges.push([id, Math.round(box.left-frame.left), Math.round(box.top-frame.top)]);
  }
  return {width:frame.width, height:frame.height, badges};
}

let inFlight = false;
async function render(phone, observation, signal) {
  await import('./vendor/html2canvas-1.4.1.min.js');
  const stillCurrent = () => !signal.aborted && eligible(phone) &&
    window.SaathiReader.read(phone).key === observation.key;
  if (!stillCurrent()) return;
  const screen = phone.el.screen, before = positions(observation, screen);
  if (!before.width || !before.height) return;
  const scale = Math.min(2, 1200 / Math.max(before.width, before.height));
  let cloneFrame;
  try {
    const canvas = await window.html2canvas(screen, {
      scale, logging:false, imageTimeout:900, backgroundColor:'#17171a',
      ignoreElements:el => el.matches(omit),
      onclone(doc, copy) {
        cloneFrame = doc.defaultView.frameElement;
        for (const el of copy.querySelectorAll(mask)) el.style.setProperty('opacity','0','important');
      }
    });
    if (!stillCurrent() || JSON.stringify(positions(window.SaathiReader.read(phone),screen)) !== JSON.stringify(before)) return;
    const ctx = canvas.getContext('2d');
    // The renderer leaves its document transform on the context. Start in
    // screen-relative CSS pixels so each badge actually labels its own control.
    ctx.setTransform(canvas.width / before.width,0,0,canvas.height / before.height,0,0);
    ctx.font = 'bold 11px sans-serif';
    ctx.textBaseline = 'middle';
    for (const [id,x,y] of before.badges) {
      const width = Math.ceil(ctx.measureText(id).width) + 6;
      const left = Math.max(0,Math.min(x,before.width-width)), top = Math.max(0,Math.min(y,before.height-15));
      ctx.fillStyle = '#66378a';
      ctx.fillRect(left,top,width,15);
      ctx.fillStyle = '#fff';
      ctx.fillText(id,left+3,top+8);
    }
    for (const quality of [.78,.55]) {
      const jpeg = canvas.toDataURL('image/jpeg',quality);
      if (jpeg.startsWith('data:image/jpeg;base64,') && jpeg.length <= 800023) return jpeg.slice(23);
    }
  } finally {
    cloneFrame?.remove();
  }
}

export async function capture(phone, observation, signal) {
  if (observation.private || signal.aborted || inFlight || !eligible(phone)) return;
  inFlight = true;
  let timeout;
  try {
    return await Promise.race([
      render(phone,observation,signal).finally(() => { inFlight = false; }),
      new Promise(resolve => { timeout = setTimeout(resolve,1800); })
    ]);
  } finally {
    clearTimeout(timeout);
  }
}
