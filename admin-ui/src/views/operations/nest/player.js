  const hudIcons = import.meta.glob('./hud/*.png', { eager: true, query: '?url', import: 'default' });
  const names = ['清醒待机', '趴下入睡', '睡眠待机', '触摸唤醒', '吃饭', '喝水', '生气'];
  const instructions = ['静置 30 秒后入睡', '此时触摸，会在趴稳后唤醒', '触摸睡着的小鸟，唤醒它', '正在醒来，即将回到清醒待机', '吃完后回到清醒待机', '喝完后回到清醒待机', '生气回应结束后回到清醒待机'];

  export const createNestPlayer = (container, { birdId, actionCodes, resolveClip, resolvePoster, title = '桂花鸟', soundEnabled = [], extraActions = [], triggerSlots = {} }) => {
    const view = document.createElement('div');
    view.className = 'nest-player';
    const icon = key => '<img src="' + hudIcons['./hud/'+key+'.png'] + '" alt="" draggable="false">';
    view.innerHTML = `<div class="np-frame"><i class="np-keys" aria-hidden="true"></i><div class="np-glass">
      <div class="np-stage">
        <video class="np-film np-film-active" playsinline muted preload="auto"></video>
        <video class="np-film" playsinline muted preload="auto"></video>
      </div>
      <button type="button" class="np-touch" aria-label="触摸小鸟"></button>
      <div class="np-hud" aria-hidden="true">
        <div class="np-system"><strong>12:48</strong><span class="np-system-right">4G <b class="np-battery"></b></span></div>
        <span class="np-camera"></span>
        <div class="np-identity"><img class="np-avatar" src="${new URL('./hud/avatar.webp',import.meta.url).href}" alt=""><span class="np-who"><b></b><small>⌖ 我的小窝</small></span><i class="np-split"></i><span class="np-recovery">${icon('spark-dim')}同步中</span><span class="np-points">${icon('feather')}<b>39</b><small>叽分</small></span></div>
        <div class="np-capsule"><i></i><b></b></div>
        <div class="np-stats"><span>${icon('hunger')}饱食 0%</span><span>${icon('water')}水分 0%</span><span>${icon('mood')}心情 100%</span></div>
        <div class="np-tools"><span class="np-gift">${icon('supply')}</span>${icon('checkin')}${icon('ar')}${icon('video')}<i class="np-diary"><i></i></i></div>
        <div class="np-dock">${icon('home')}${icon('shop')}</div><span class="np-home"></span>
      </div>
      <button type="button" class="np-retry" hidden>重新播放</button>
      </div></div>
      <div class="np-monitor"><div class="np-state" role="status"><span></span></div>
      <button type="button" class="np-sound" aria-label="开启原声" aria-pressed="false">原声关</button></div>
      <p class="np-hint" aria-live="polite"></p>
      <div class="np-controls"><button type="button" class="np-touch-btn">唤醒小鸟</button><button type="button" class="np-sleep">立即入睡</button></div>
      <div class="np-controls np-extra-controls np-food" role="group" aria-label="饮食照料"></div>
      <div class="np-controls np-extra-controls np-emotion" role="group" aria-label="情绪表达"></div>`;
    container.replaceChildren(view);
    const find = selector => view.querySelector(selector);
    find('.np-who b').textContent = title;
    const videos = Array.from(view.querySelectorAll('.np-film'));
    videos.forEach(v => v.setAttribute('aria-label', title + '互动试玩'));
    let activeIdx = 0;
    let visibleIdx = 0;
    const activeVideo = () => videos[activeIdx];
    const standbyVideo = () => videos[1 - activeIdx];
    const touch = find('.np-touch-btn');
    const touchArea = find('.np-touch');
    const sound = find('.np-sound');
    const sleep = find('.np-sleep');
    const retry = find('.np-retry');
    const hint = find('.np-hint');
    let awakeSince = Date.now();
    let phase = 0;
    let previewOnce = false;
    let generation = 0;
    let timer;
    let revealTimer;
    let wakePending = false;
    let audible = false;
    let disposed = false;
    let suspended = false;
    const clipUrl = slot => {
      const code = actionCodes[slot];
      return code ? resolveClip(birdId, code) : null;
    };
    const posterUrl = (slot, source) => {
      const code = actionCodes[slot];
      const custom = code && typeof resolvePoster === 'function' ? resolvePoster(birdId, code) : null;
      if (custom) return custom;
      return source && /(?:^|\/)media\/0[1-5]\.mp4$/.test(source) ? source.replace(/\.mp4$/, '.jpg') : null;
    };
    const customNames = new Map();
    const foodSlots = new Set([4,5]);
    for (const {slot, label, group} of extraActions) {
      if (Number.isInteger(slot) && slot >= 7 && typeof label === 'string' && label.trim()) {
        customNames.set(slot, label.trim());
        if (group === 'food') foodSlots.add(slot);
      }
    }
    const feedSlot = Number.isInteger(triggerSlots.feed) && triggerSlots.feed >= 0 ? triggerSlots.feed : 4;
    const waterSlot = Number.isInteger(triggerSlots.water) && triggerSlots.water >= 0 ? triggerSlots.water : 5;
    const angrySlot = Number.isInteger(triggerSlots.foot_tap) && triggerSlots.foot_tap >= 0 ? triggerSlots.foot_tap : 6;
    const extras = [[feedSlot, '喂食'], [waterSlot, '喂水'], [angrySlot, '模拟生气'], ...customNames].map(([slot, label], idx) => {
      const button = document.createElement('button');
      button.type = 'button';
      button.textContent = clipUrl(slot) ? label : label + ' · 待配置';
      button.onclick = () => {
        awakeSince = Date.now();
        show(slot);
      };
      const isFood = idx < 2 || (idx >= 3 && foodSlots.has(slot));
      find(isFood ? '.np-food' : '.np-emotion').appendChild(button);
      return {button, slot};
    });

    function updateSound() {
      activeVideo().muted = !audible || soundEnabled[phase] === false;
      standbyVideo().muted = true;
      sound.textContent = audible ? '原声开' : '原声关';
      sound.setAttribute('aria-pressed', String(audible));
      sound.setAttribute('aria-label', audible ? '关闭原声' : '开启原声');
    }

    function scheduleSleep() {
      clearTimeout(timer);
      if (!previewOnce && phase === 0 && !sleep.disabled && !document.hidden && !activeVideo().paused && !disposed && !suspended) {
        timer = setTimeout(() => show(1), Math.max(0, awakeSince + 30000 - Date.now()));
      }
    }

    function playbackError(autoplayBlocked) {
      clearTimeout(timer);
      retry.hidden = false;
      retry.textContent = autoplayBlocked ? '开始播放' : '重新播放';
      hint.textContent = autoplayBlocked ? '点「开始播放」启动试玩' : '视频播放失败，请重试或更换这个动作的素材';
    }

    function nextPrewarmSlot() {
      if (previewOnce) return 0;
      if (phase === 1) return wakePending ? 3 : 2;
      if (phase === 2) return 3;
      if (phase === 0) return [1, 2, 3].every(clipUrl) ? 1 : -1;
      return 0;
    }

    function prewarm(slot) {
      if (disposed || slot < 0) return;
      const standby = standbyVideo();
      if (standby === videos[visibleIdx]) return;
      const source = clipUrl(slot);
      if (!source || (standby.dataset.src === source && !standby.error)) return;
      standby.pause();
      standby.muted = true;
      standby.loop = false;
      const poster = posterUrl(slot, source);
      if (poster) standby.poster = poster;
      else standby.removeAttribute('poster');
      standby.dataset.src = source;
      standby.src = source;
      standby.load();
    }

    function reveal(current, targetIdx) {
      if (disposed || current !== generation) return;
      clearTimeout(revealTimer);
      revealTimer = null;
      if (visibleIdx !== targetIdx) {
        const prev = videos[visibleIdx];
        videos[targetIdx].classList.add('np-film-active');
        prev.classList.remove('np-film-active');
        prev.pause();
        visibleIdx = targetIdx;
      }
      prewarm(nextPrewarmSlot());
    }

    function play() {
      const current = generation;
      const video = activeVideo();
      if (disposed || suspended || document.hidden || !video.hasAttribute('src')) return;
      video.play().catch(error => {
        if (!disposed && current === generation && error.name !== 'AbortError') {
          playbackError(error.name === 'NotAllowedError');
        }
      });
    }

    function clearVideoEl(v) {
      v.pause();
      v.removeAttribute('poster');
      v.removeAttribute('src');
      delete v.dataset.src;
      v.load();
    }

    function show(next, single = false) {
      if (disposed) return;
      clearTimeout(timer);
      clearTimeout(revealTimer);
      revealTimer = null;
      generation++;
      phase = next;
      previewOnce = single;
      wakePending = false;
      view.dataset.phase = String(next);
      find('.np-state span').textContent = names[next] || customNames.get(next);
      hint.textContent = single ? '单条试看，播完回到清醒待机' : instructions[next] || '情绪回应结束后回到清醒待机';
      const source = clipUrl(next);
      sleep.disabled = single || next !== 0 || !source || ![1, 2, 3].every(clipUrl);
      extras.forEach(({button, slot}) => {
        button.disabled = !clipUrl(slot);
      });
      touch.disabled = single || (next !== 1 && next !== 2) || !source || !clipUrl(3);
      touchArea.disabled = touch.disabled;
      touch.textContent = '唤醒小鸟';
      retry.hidden = true;
      if (!source) {
        videos.forEach(clearVideoEl);
        hint.textContent = '请先配置' + (names[next] || customNames.get(next)) + '视频';
        return;
      }
      const prevVisible = videos[visibleIdx];
      const keepPrevFrame = prevVisible.hasAttribute('src') && prevVisible.readyState >= 2;
      const targetIdx = keepPrevFrame ? 1 - visibleIdx : visibleIdx;
      activeIdx = targetIdx;
      const video = videos[targetIdx];
      video.loop = !single && (next === 0 || next === 2);
      updateSound();
      const poster = posterUrl(next, source);
      if (poster) video.poster = poster;
      else video.removeAttribute('poster');
      if (video.dataset.src === source && !video.error) {
        if (video.readyState >= 1) {
          try { video.currentTime = 0; } catch {}
        }
      } else {
        video.dataset.src = source;
        video.src = source;
      }
      if (!keepPrevFrame) {
        videos[targetIdx].classList.add('np-film-active');
        videos[1 - targetIdx].classList.remove('np-film-active');
        visibleIdx = targetIdx;
      }
      play();
    }

    const SCENE_FOOT_BOX = { minU: 0.26, maxU: 0.74, minV: 0.73, maxV: 0.86 };

    function isFootClick(event) {
      if (!event || typeof event.clientX !== 'number' || typeof event.clientY !== 'number') return false;
      const rect = touchArea.getBoundingClientRect();
      if (!rect || rect.width <= 0 || rect.height <= 0) return false;
      const scale = Math.max(rect.width / 1080, rect.height / 1920);
      const drawnW = 1080 * scale;
      const drawnH = 1920 * scale;
      const offsetX = rect.left + (rect.width - drawnW) / 2;
      const offsetY = rect.top + (rect.height - drawnH) / 2;
      const u = (event.clientX - offsetX) / drawnW;
      const v = (event.clientY - offsetY) / drawnH;
      return u >= SCENE_FOOT_BOX.minU && u <= SCENE_FOOT_BOX.maxU &&
        v >= SCENE_FOOT_BOX.minV && v <= SCENE_FOOT_BOX.maxV;
    }

    function tap(event) {
      if (phase === 1) {
        if (!wakePending) {
          awakeSince = Date.now();
          wakePending = true;
          hint.textContent = '已收到触摸，趴稳后会自动唤醒';
          prewarm(3);
        }
      } else if (phase === 2) {
        awakeSince = Date.now();
        show(3);
      } else if (phase === 0 && event && event.currentTarget === touchArea && clipUrl(angrySlot) && isFootClick(event)) {
        awakeSince = Date.now();
        show(angrySlot);
      }
    }

    videos.forEach((v, idx) => {
      v.onended = () => {
        if (disposed || idx !== activeIdx) return;
        if (previewOnce) awakeSince = Date.now();
        show(!previewOnce && phase === 1 ? (wakePending ? 3 : 2) : 0);
      };
      v.onerror = () => {
        if (disposed || idx !== activeIdx) return;
        if (v.hasAttribute('src')) playbackError(false);
      };
      v.onplaying = () => {
        if (disposed || idx !== activeIdx) return;
        retry.hidden = true;
        scheduleSleep();
        const current = generation;
        if (visibleIdx === idx) {
          prewarm(nextPrewarmSlot());
          return;
        }
        clearTimeout(revealTimer);
        revealTimer = setTimeout(() => reveal(current, idx), 100);
        if (typeof v.requestVideoFrameCallback === 'function') {
          v.requestVideoFrameCallback(() => reveal(current, idx));
        } else {
          requestAnimationFrame(() => reveal(current, idx));
        }
      };
    });
    touch.onclick = touchArea.onclick = tap;
    sleep.onclick = () => show(1);
    sound.onclick = () => {
      audible = !audible;
      updateSound();
      if (!retry.hidden) play();
    };
    retry.onclick = () => {
      const video = activeVideo();
      if (video.error) {
        if (video.dataset.src) video.src = video.dataset.src;
        video.load();
      }
      if (phase === 0) awakeSince = Date.now();
      play();
    };
    function visibility() {
      if (document.hidden || suspended) {
        clearTimeout(timer);
        videos.forEach(v => v.pause());
      } else {
        awakeSince = Date.now();
        play();
      }
    }
    document.addEventListener('visibilitychange', visibility);
    show(0);
    return {
      previewAction(code) {
        const slot = actionCodes.indexOf(code);
        if (disposed || slot < 0 || !clipUrl(slot)) return false;
        show(slot, true);
        return true;
      },
      suspend() { suspended = true; visibility(); },
      resume() { suspended = false; visibility(); },
      destroy() {
        disposed = true;
        clearTimeout(timer);
        clearTimeout(revealTimer);
        document.removeEventListener('visibilitychange', visibility);
        videos.forEach(v => {
          v.onended = v.onerror = v.onplaying = null;
          clearVideoEl(v);
        });
        view.remove();
      }
    };
  };
