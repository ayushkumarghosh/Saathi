/* The simulator equivalent of Android's accessibility snapshot. Only screen is
   serialized. The guide and screenshot badges use geometry locally. */
(() => {
  'use strict';
  const guideUi = '[data-saathi-overlay]';
  const editable = 'input:not([type=button]):not([type=checkbox]):not([type=radio]):not([type=range]),textarea,[contenteditable]:not([contenteditable=false])';
  const controls = 'button,[data-action],[role=button],[role=switch],[role=checkbox],[role=slider],a[href],input,textarea,select,[contenteditable=true]';
  const headings = 'h1,h2,h3,[role=heading],.ngst-abtitle,.ngdlg-title,[role=dialog][aria-label]';
  const privatePage = /password|passcode|credential|fingerprint|face unlock|screen lock|\baccounts?\b|payment|wallet|wi.fi|^internet$|bluetooth|security|privacy|notification history|personal (info|data)|emergency information|developer options|reset options|sim cards?|sign[ -]?in|log[ -]?in|verification code/i;
  const sensitiveLabel = /@|(?:\d[ -]?){6,}|(?:[0-9a-f]{2}:){3}/i;
  const credential = /user.?name|e.?mail|password|passcode|verification|one.?time|\botp\b|cc-number|cc-csc/i;
  const navigation = new Set(['saathi', 'home', 'drawer', 'recents']);
  const privateApps = new Set(['lock', 'android-pay', 'device-policy', 'emergency-info']);
  const denied = '[hidden],[inert],[aria-hidden=true],.ng-overlay-ghost,.ng-motion-ghost,[data-sensitive],.ngst-summary,[class*="-summary"],[class*="-value"],[class*="notification-row"]';
  const fixedNav = {back:'Back', home:'Home', recents:'Overview', overview:'Overview'};
  let focusedField = null;
  function clear() { focusedField = null; }
  function focused(el) {
    if (document.activeElement?.closest(guideUi)) return focusedField === el;
    return document.activeElement === el;
  }

  function cleaned(raw) {
    const value = (raw || '').replace(/\s+/g, ' ').trim();
    return value.length <= 120 && !sensitiveLabel.test(value) ? value : '';
  }

  function intersect(a, b) {
    const left = Math.max(a.left, b.left), right = Math.min(a.right, b.right);
    const top = Math.max(a.top, b.top), bottom = Math.min(a.bottom, b.bottom);
    return right - left >= 1 && bottom - top >= 1 ? {left, top, right, bottom} : null;
  }

  function geometry(el, frame) {
    if (!el?.isConnected || el.closest(guideUi + ',' + denied)) return null;
    let box = intersect(el.getBoundingClientRect(), frame.getBoundingClientRect());
    for (let node = el; box && node && node !== frame.parentElement; node = node.parentElement) {
      const css = getComputedStyle(node);
      if (css.display === 'none' || css.visibility !== 'visible' || Number(css.opacity) < .05) return null;
      if (node !== el && /(hidden|clip|auto|scroll)/.test(css.overflowX + css.overflowY)) {
        box = intersect(box, node.getBoundingClientRect());
      }
    }
    return box;
  }

  function visible(el, frame) {
    const box = geometry(el, frame);
    if (!box) return false;
    // On a long row, a switch or floating button may cover its middle. Check
    // two more interior points; never report controls hidden behind a dialog.
    for (const f of [.5, .18, .82]) {
      const x = box.left + (box.right - box.left) * f;
      const y = (box.top + box.bottom) / 2;
      const hit = document.elementsFromPoint(x, y).find(node => !node.closest(guideUi));
      if (hit && (el.contains(hit) || (hit.contains(el) && getComputedStyle(el).pointerEvents === 'none'))) return true;
    }
    return false;
  }

  function textOutsideFields(el) {
    const parts = [];
    const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      const parent = walker.currentNode.parentElement;
      if (parent.closest(editable + ',' + denied + ',svg,script,style,small,select')) continue;
      if (parent.closest(controls) && parent.closest(controls) !== el && el.contains(parent.closest(controls))) continue;
      const text = walker.currentNode.textContent.trim();
      if (text && geometry(parent, document.getElementById('screen'))) parts.push(text);
      if (parts.length > 5) return '';
    }
    return cleaned(parts.join(' '));
  }

  function fieldLabel(el) {
    return cleaned(el.getAttribute('placeholder')) ||
      cleaned(el.labels?.[0] && textOutsideFields(el.labels[0])) || 'Text field';
  }

  function describe(el) {
    if (el.closest(editable) && !el.matches(editable)) return null;
    const field = el.matches(editable);
    if (!field && el.querySelector(editable)) return null;
    const states = [];
    if (field && focused(el)) states.push('focused');
    if (el.getAttribute('aria-selected') === 'true' || el.classList.contains('on') || el.checked) states.push('selected');
    if (el.hasAttribute('aria-expanded')) states.push(el.getAttribute('aria-expanded') === 'true' ? 'expanded' : 'collapsed');
    let role = 'Button', label;
    if (field) {
      role = 'TextField';
      label = fieldLabel(el);
    } else {
      const title = el.querySelector('.ngst-title');
      label = cleaned(el.getAttribute('aria-label')) || (title && textOutsideFields(title)) || textOutsideFields(el);
      if (el.matches('[role=slider],input[type=range]')) role = 'SeekBar';
      const toggle = el.querySelector('.ngw-switch,.ngst-check') || (el.matches('[role=switch],input[type=checkbox]') ? el : null);
      if (toggle && label) {
        role = 'Switch';
        label += toggle.checked || toggle.classList.contains('on') || toggle.getAttribute('aria-checked') === 'true' ? ' (on)' : ' (off)';
      }
    }
    return label ? {label, role, states} : null;
  }

  function scroller(root, frame) {
    let best, maxArea = 0;
    for (const el of [root, ...root.querySelectorAll('div,section,main,ul,ol')].slice(0, 1000)) {
      if (el.scrollHeight <= el.clientHeight + 2 && el.scrollWidth <= el.clientWidth + 2) continue;
      const css = getComputedStyle(el), directions = [];
      if (/auto|scroll/.test(css.overflowY)) {
        if (el.scrollHeight - el.scrollTop - el.clientHeight > 2) directions.push('swipe_up');
        if (el.scrollTop > 2) directions.push('swipe_down');
      }
      if (/auto|scroll/.test(css.overflowX)) {
        if (el.scrollWidth - el.scrollLeft - el.clientWidth > 2) directions.push('swipe_left');
        if (el.scrollLeft > 2) directions.push('swipe_right');
      }
      if (!directions.length) continue;
      const rect = geometry(el, frame);
      if (!rect) continue;
      const area = (rect.right - rect.left) * (rect.bottom - rect.top);
      if (area > maxArea && visible(el, frame)) { best = {element:el, directions}; maxArea = area; }
    }
    return best;
  }

  function read(c) {
    const {screen:frame, nav, overlay, viewport} = c.el;
    const view = c.ui.view, shade = !!overlay.querySelector('.ngsh');
    const overlayActive = !!(c.ui.overlay && overlay.firstElementChild);
    const root = overlayActive ? overlay : viewport;
    const privateResult = {private:true, reason:'This screen is private.', screen:null, key:'private', targets:new Map()};
    if (privateApps.has(view) || c.ui.sleeping || c.ui.power) return privateResult;
    if (view === 'settings') {
      const settingsPage = c.ui.settings?.stack?.at(-1);
      // A modal can cover the toolbar of an already private settings page.
      if (privatePage.test(settingsPage?.title || '') ||
          /account|wifi|bluetooth|credential|fingerprint|security|password|payment|developer_options|factory_reset/i.test(settingsPage?.screen || '')) return privateResult;
    }
    if (!document.activeElement?.closest(guideUi)) focusedField = document.activeElement?.matches(editable) ? document.activeElement : null;
    const isNav = shade || navigation.has(view);
    const surface = isNav ? 'navigation' : view === 'settings' ? 'settings' : 'app';
    const screen = {surface, headings:[], controls:[], scrollable:false, scrollGestures:[]};
    const targets = new Map();
    const addHeading = label => { if (label && !screen.headings.includes(label) && screen.headings.length < 16) screen.headings.push(label); };
    addHeading(shade ? 'Quick Settings and notification shade' : ({home:'Home launcher', drawer:'Apps', recents:'Overview', saathi:'Saathi'})[view] || cleaned(c.title(view)));
    function add(el, label, role = 'Button', states = []) {
      if (!el || !label || screen.controls.length === 64 || el.disabled || el.getAttribute('aria-disabled') === 'true' || !visible(el, frame)) return;
      const id = 'c' + screen.controls.length;
      screen.controls.push({id, label, role, actionable:true, states});
      targets.set(id, el);
    }

    if (!isNav || overlayActive) {
      for (const field of root.querySelectorAll('input,textarea,[contenteditable=true]')) {
        // A keyboard, prompt or guide card can briefly cover a credential
        // editor without changing the privacy of the underlying screen.
        if (field.closest(guideUi) || !geometry(field, frame)) continue;
        if (field.matches('input[type=password],input[type=email]') || credential.test([field.autocomplete, field.id, field.name, field.placeholder, field.getAttribute('aria-label')].join(' '))) return privateResult;
      }
      if (shade && (c.ui.shade?.detail || overlay.querySelector('.ngqs-detail'))) return privateResult;
      if (!shade) {
        for (const el of root.querySelectorAll(headings)) {
          if (el.closest(guideUi + ',' + editable) || !visible(el, frame)) continue;
          const title = cleaned(el.getAttribute('aria-label')) || textOutsideFields(el);
          if (privatePage.test(title)) return privateResult;
          addHeading(title);
        }
        if (screen.headings.some(label => privatePage.test(label))) return privateResult;
      }
    }
    // A custom control can mirror an editor's contents in its aria-label
    // or in a separate heading (e.g. "Search for …"). Compare on-device only.
    const values = [];
    if (!shade && view !== 'saathi' && view !== 'recents') {
      for (const field of root.querySelectorAll(editable)) {
        if (field.closest(guideUi + ',[data-saathi-app]') || !geometry(field, frame)) continue;
        const value = (field.isContentEditable ? field.textContent : field.value)?.trim().toLowerCase();
        if (value) values.push(value);
      }
    }
    function echoesInput(label) {
      const lower = label.toLowerCase();
      return values.some(value => lower === value || (value.length >= 2 && lower.includes(value)));
    }
    screen.headings = screen.headings.filter(label => !echoesInput(label));
    // Reserve the navigation buttons even on dense screens. Never traverse a
    // launcher widget, notification, QS tile, recent-app preview or guide form.
    for (const key of nav.querySelectorAll('button[data-key]')) {
      const dismiss = key.dataset.key === 'back' && window.NG.ime?.open();
      add(key, dismiss ? 'Hide keyboard' : fixedNav[key.dataset.key]);
    }
    if (shade) {
      for (const [action, label] of [['ngqs-expand', 'Expand or collapse Quick Settings'], ['ngqs-settings', 'Settings'], ['ngqs-edit', 'Edit Quick Settings']]) add(root.querySelector('[data-action="'+action+'"]'), label);
    } else {
      if (!overlayActive && isNav) add(c.el.status, 'Top edge of screen', 'SwipeDownGesture');
      if (isNav && !overlayActive) {
        for (const el of root.querySelectorAll('[data-action="ngh-app"],[data-action="ngd-app"],[data-action="ngh-allapps"],[data-action="ngh-folder"]')) {
          if (el.closest(guideUi) || (view !== 'home' && view !== 'drawer')) continue;
          const model = window.NG.appsData[el.dataset.app];
          const name = model?.label?.en || ({'ngh-allapps':'Apps', 'ngh-folder':'Folder'})[el.dataset.action];
          add(el, name, 'App shortcut');
        }
        if (view === 'drawer') { const field = root.querySelector('input'); if (field) add(field, fieldLabel(field), 'TextField', focused(field) ? ['focused'] : []); }
        if (view === 'recents') for (const el of root.querySelectorAll('.ngrc-task[data-task]')) {
          const name = window.NG.appsData[el.dataset.task]?.label?.en;
          if (name) add(el, name, 'App shortcut');
        }
      } else if (!isNav || overlayActive) {
        for (const el of root.querySelectorAll(controls)) {
          if (screen.controls.length === 64) break;
          if (el.closest(guideUi + ',' + denied + ',[data-saathi-app]') || !visible(el, frame)) continue;
          const desc = describe(el);
          if (desc?.role === 'TextField' && echoesInput(desc.label)) desc.label = 'Text field';
          if (desc && !echoesInput(desc.label)) add(el, desc.label, desc.role, desc.states);
        }
      }
    }
    let scroll = (!isNav || view === 'drawer') && scroller(root, frame);
    // Launcher pages move by transform in response to a horizontal drag. A
    // CSS overflow check alone cannot discover their supported directions.
    if (view === 'home' && !overlayActive && !c.ui.home?.folder && !c.ui.home?.dragging) {
      const launcher = root.querySelector('.ngh');
      const page = c.ui.home?.page;
      if (launcher && Number.isInteger(page) && visible(launcher, frame)) {
        const last = launcher.querySelectorAll('.ngh-page:not(.ngh-extra)').length;
        const directions = [];
        if (page < last) directions.push('swipe_left');
        if (page > (c.ui.home.overview ? 1 : 0)) directions.push('swipe_right');
        if (directions.length) scroll = {element:launcher, directions};
      }
    }
    if (scroll) { screen.scrollable = true; screen.scrollGestures = scroll.directions; }
    // Include the simulator view locally even when two views have identical text.
    const key = JSON.stringify([view, c.ui.sub, c.ui.overlay, screen]);
    return {private:false, reason:'', screen, key, targets, scrollTarget:scroll?.element};
  }

  function ground(observation, advice) {
    if (!observation || observation.private || !advice) return null;
    if (advice.kind === 'scroll') return observation.screen.scrollGestures.includes(advice.gesture) ? observation.scrollTarget : null;
    const control = observation.screen.controls.find(row => row.id === advice.targetId);
    if (!control || !control.actionable) return null;
    if (advice.kind === 'sign_in' && (observation.screen.surface === 'navigation' || ['TextField','SeekBar','SwipeDownGesture'].includes(control.role))) return null;
    if (!['highlight','sign_in'].includes(advice.kind)) return null;
    const valid = control.role === 'SwipeDownGesture' ? advice.gesture === 'swipe_down'
      : control.role === 'SeekBar' ? ['tap','swipe_left','swipe_right','swipe_down','swipe_up'].includes(advice.gesture) : advice.gesture === 'tap';
    const target = observation.targets.get(control.id);
    return valid && target?.isConnected ? target : null;
  }
  window.SaathiReader = {read, ground, geometry, clear};
})();
