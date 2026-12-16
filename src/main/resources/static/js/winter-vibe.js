(function () {
  'use strict';

  const STORAGE_KEY = 'brahmoz_winter_vibe_paused';
  const canvas = document.getElementById('winter-snow-canvas');
  const toggleBtn = document.getElementById('winter-vibe-toggle');
  const toggleLabel = document.getElementById('winter-vibe-label');
  if (!canvas || !toggleBtn) return;

  const ctx = canvas.getContext('2d');
  const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');

  let width = 0;
  let height = 0;
  let flakes = [];
  let rafId = null;
  let isPaused = false;

  // Respect saved preference, or default to paused if user prefers reduced motion
  const saved = localStorage.getItem(STORAGE_KEY);
  if (saved !== null) {
    isPaused = saved === 'true';
  } else {
    isPaused = motionQuery.matches;
  }

  function resize() {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    width = window.innerWidth;
    height = window.innerHeight;
    canvas.width = Math.floor(width * dpr);
    canvas.height = Math.floor(height * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function createFlakes() {
    const count = Math.min(85, Math.max(36, Math.floor(width / 20)));
    flakes = [];
    for (let i = 0; i < count; i++) {
      const isCrystal = i % 6 === 0;
      flakes.push({
        x: Math.random() * width,
        y: Math.random() * height,
        r: isCrystal ? 2.6 + Math.random() * 2.8 : 0.9 + Math.random() * 2.1,
        speedY: isCrystal ? 0.35 + Math.random() * 0.55 : 0.45 + Math.random() * 1.0,
        drift: (Math.random() - 0.5) * 0.35,
        phase: Math.random() * Math.PI * 2,
        rot: Math.random() * Math.PI * 2,
        rotSpeed: (Math.random() - 0.5) * 0.012,
        opacity: isCrystal ? 0.45 + Math.random() * 0.45 : 0.25 + Math.random() * 0.55,
        isCrystal
      });
    }
  }

  function drawCrystal(x, y, radius, alpha, rot) {
    ctx.save();
    ctx.translate(x, y);
    ctx.rotate(rot);
    ctx.strokeStyle = `rgba(228, 248, 255, ${alpha})`;
    ctx.lineWidth = 1;
    ctx.lineCap = 'round';
    const arm = radius * 2.1;
    const twig = arm * 0.42;
    const twigPos = arm * 0.58;
    for (let i = 0; i < 6; i++) {
      ctx.rotate(Math.PI / 3);
      ctx.beginPath();
      ctx.moveTo(0, 0);
      ctx.lineTo(arm, 0);
      ctx.moveTo(twigPos, 0);
      ctx.lineTo(twigPos + twig * 0.7, twig * 0.65);
      ctx.moveTo(twigPos, 0);
      ctx.lineTo(twigPos + twig * 0.7, -twig * 0.65);
      ctx.stroke();
    }
    ctx.restore();
  }

  function step() {
    if (isPaused || document.hidden) {
      rafId = null;
      return;
    }

    ctx.clearRect(0, 0, width, height);

    for (let i = 0; i < flakes.length; i++) {
      const f = flakes[i];
      f.phase += 0.014;
      f.rot += f.rotSpeed;
      f.y += f.speedY;
      f.x += f.drift + Math.sin(f.phase) * 0.28;

      if (f.y > height + 16) {
        f.y = -16;
        f.x = Math.random() * width;
      }
      if (f.x > width + 16) f.x = -16;
      if (f.x < -16) f.x = width + 16;

      if (f.isCrystal) {
        drawCrystal(f.x, f.y, f.r, f.opacity, f.rot);
      } else {
        ctx.beginPath();
        ctx.arc(f.x, f.y, f.r, 0, Math.PI * 2);
        ctx.fillStyle = `rgba(232, 248, 255, ${f.opacity})`;
        ctx.fill();
      }
    }

    rafId = window.requestAnimationFrame(step);
  }

  function syncUI() {
    document.body.classList.toggle('winter-vibe-paused', isPaused);
    toggleBtn.setAttribute('aria-pressed', String(!isPaused));
    toggleBtn.title = isPaused ? 'Enable winter & Xmas effects' : 'Pause winter & Xmas effects';

    if (isPaused) {
      if (rafId !== null) {
        window.cancelAnimationFrame(rafId);
        rafId = null;
      }
      ctx.clearRect(0, 0, width, height);
    } else if (rafId === null && !motionQuery.matches) {
      rafId = window.requestAnimationFrame(step);
    }
  }

  toggleBtn.addEventListener('click', function () {
    isPaused = !isPaused;
    localStorage.setItem(STORAGE_KEY, String(isPaused));
    syncUI();
  });

  document.addEventListener('visibilitychange', function () {
    if (!document.hidden && !isPaused && rafId === null && !motionQuery.matches) {
      rafId = window.requestAnimationFrame(step);
    }
  });

  motionQuery.addEventListener('change', function (e) {
    if (localStorage.getItem(STORAGE_KEY) === null) {
      isPaused = e.matches;
      syncUI();
    }
  });

  window.addEventListener('resize', function () {
    resize();
    createFlakes();
  });

  resize();
  createFlakes();
  syncUI();
})();
