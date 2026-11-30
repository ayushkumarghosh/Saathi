(() => {
  if (!document.documentElement.classList.contains('saathi-embed')) return;

  // Keep the editor focused through pointerup. Otherwise Gboard's blur handler
  // can close it before the navigation bar dispatches the Back click.
  document.addEventListener('pointerdown', event => {
    if (NG.ime?.open() && event.target.closest('.ngnb-key[data-key="back"]')) event.preventDefault();
  }, true);

  NG.appsData.saathi = {
    pkg: 'app.saathi', cls: 'app.saathi.MainActivity', label: {en: 'Saathi'},
    icon: '../../../saathi-handshake.png', color: '#166454', version: '0.1',
    codeSize: 0, targetSdk: 36, permGroups: []
  };
  function vacancy(page, width = 1, height = 1) {
    for (let y = 0; y <= 5 - height; y++) {
      for (let x = 0; x <= 5 - width; x++) {
        if (page.every(item => x >= item.x + (item.spanX || 1) || y >= item.y + (item.spanY || 1)
          || x + width <= item.x || y + height <= item.y)) return {x, y};
      }
    }
    return null;
  }
  function placeShortcut(pages) {
    const first = pages[0] ||= [];
    if (first.some(item => item.app === 'saathi')) return;
    let cell = vacancy(first);
    if (!cell) {
      // Prefer the last ordinary shortcut. Even an all-widget page keeps all its items.
      const index = first.findLastIndex(item => item.type === 'app' || item.type === 'shortcut');
      const [item] = first.splice(index < 0 ? first.length - 1 : index, 1);
      cell = {x: item.x, y: item.y};
      for (let p = 1; ; p++) {
        const page = pages[p] ||= [];
        const spot = vacancy(page, item.spanX || 1, item.spanY || 1);
        if (!spot) continue;
        page.push({...item, ...spot});
        break;
      }
    }
    first.push({type: 'app', app: 'saathi', ...cell});
  }
  window.SaathiLauncher = {placeShortcut};
})();
