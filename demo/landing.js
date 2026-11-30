const stage = document.getElementById('simulator');
const expand = document.getElementById('expand');
const guide = document.getElementById('guide');

async function toggleSimulator() {
  if (stage.classList.contains('expanded')) {
    stage.classList.remove('expanded');
    syncExpanded();
    return;
  }
  if (document.fullscreenElement === stage) {
    await document.exitFullscreen();
    return;
  }
  try {
    await stage.requestFullscreen();
  } catch {
    stage.classList.add('expanded');
    syncExpanded();
  }
}

expand.addEventListener('click', toggleSimulator);
document.getElementById('launch').addEventListener('click', toggleSimulator);
function syncExpanded() {
  const label = document.fullscreenElement === stage || stage.classList.contains('expanded') ? 'Exit full screen' : 'Expand simulator';
  expand.setAttribute('aria-label', label);
  expand.title = label;
}
document.addEventListener('fullscreenchange', syncExpanded);
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && stage.classList.contains('expanded')) toggleSimulator();
});
document.querySelector('.guide-link').addEventListener('click', () => guide.showModal());
guide.addEventListener('click', event => {
  if (event.target === guide && !guide.matches(':hover')) guide.close();
});
