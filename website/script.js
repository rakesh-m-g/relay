(() => {
  const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  const wait = ms => new Promise(r => setTimeout(r, ms));

  /** Runs fn once, the first time el is at least `amount` on screen. */
  function whenSeen(el, fn, amount = 0.35) {
    if (!('IntersectionObserver' in window)) return fn();
    const io = new IntersectionObserver(entries => {
      if (entries.some(e => e.isIntersecting)) { io.disconnect(); fn(); }
    }, { threshold: amount });
    io.observe(el);
  }

  /* ---------------- sample songs (made up for the demo) ---------------- */
  const songs = [
    { t: 'Night Bus to Kochi', a: 'The Backwaters', d: '3:41', mb: '8.4', g: 'g1', tint: '#5a3018' },
    { t: 'Monsoon Static', a: 'Anu & the Tides', d: '4:05', mb: '9.3', g: 'g4', tint: '#45204f' },
    { t: 'Slow Ferry', a: 'Harbour Lights', d: '3:12', mb: '7.1', g: 'g3', tint: '#1d3b55' },
    { t: 'Tea Stall Radio', a: 'Vellam', d: '2:58', mb: '6.6', g: 'g2', tint: '#0d4a28' },
    { t: 'Paper Lanterns', a: 'Lumen Kid', d: '4:22', mb: '10.0', g: 'g5', tint: '#2a2450' },
  ];

  /* ---------------- hero: chat bubbles relay into the phone ---------------- */
  const stage = $('#stage');
  const chatBody = $('#chatBody');
  const list = $('#cpList');
  const count = $('#cpCount');
  const mini = $('#mini');
  const bubbles = [];

  const wave = () => Array.from({ length: 24 }, (_, i) => {
    const h = 3 + Math.round(9 * Math.abs(Math.sin(i * 1.7 + i * i * 0.13)));
    return `<i style="height:${h}px"></i>`;
  }).join('');

  songs.forEach((s, i) => {
    if (i === 3) {
      const txt = document.createElement('div');
      txt.className = 'msg text';
      txt.textContent = 'recorded this one on the ferry 😄';
      chatBody.appendChild(txt);
    }
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'msg audio';
    b.setAttribute('aria-label', `Play ${s.t} by ${s.a} in Relay`);
    b.innerHTML = `<span class="a-play"><svg><use href="#i-play"/></svg></span>
      <span><b>${s.t}</b><span class="wave">${wave()}</span><small>${s.a} · ${s.d} · ${s.mb} MB</small></span>`;
    b.addEventListener('click', () => play(i, b));
    chatBody.appendChild(b);
    bubbles.push(b);
  });

  const rows = [];
  function addRow(i) {
    const s = songs[i];
    const li = document.createElement('li');
    li.innerHTML = `<i class="${s.g}"></i><div><b>${s.t}</b><span>${s.a}</span></div><em>${s.d}</em>`;
    list.appendChild(li);
    rows[i] = li;
    const n = rows.filter(Boolean).length;
    count.textContent = `${n} song${n > 1 ? 's' : ''} found`;
    return li;
  }

  function ghostFly(from, to, label) {
    if (reduce || !to) return Promise.resolve();
    const a = from.getBoundingClientRect();
    const b = to.getBoundingClientRect();
    if (!a.width || !b.width) return Promise.resolve();
    const g = document.createElement('div');
    g.className = 'ghost';
    g.innerHTML = `<span class="gdot"><svg><use href="#i-play"/></svg></span>${label}`;
    document.body.appendChild(g);
    const x0 = a.left + 6, y0 = a.top + a.height / 2 - 15;
    const x1 = b.left + 4, y1 = b.top + b.height / 2 - 15;
    const mx = (x0 + x1) / 2, my = Math.min(y0, y1) - 60;
    const anim = g.animate([
      { transform: `translate(${x0}px, ${y0}px) scale(.6)`, opacity: 0 },
      { transform: `translate(${x0}px, ${y0}px) scale(1)`, opacity: 1, offset: .12 },
      { transform: `translate(${mx}px, ${my}px) scale(1.05)`, offset: .55 },
      { transform: `translate(${x1}px, ${y1}px) scale(.85)`, opacity: 1, offset: .9 },
      { transform: `translate(${x1}px, ${y1}px) scale(.6)`, opacity: 0 },
    ], { duration: 800, easing: 'cubic-bezier(.45,.05,.3,1)' });
    return anim.finished.then(() => g.remove(), () => g.remove());
  }

  let current = -1;
  function setPlaying(i) {
    const s = songs[i];
    current = i;
    $('#miniTitle').textContent = s.t;
    $('#miniArtist').textContent = s.a;
    $('#miniCover').className = `mini-cover ${s.g}`;
    mini.style.background = s.tint;
    mini.classList.add('on');
    const bar = $('#miniBar');
    bar.style.animation = 'none'; void bar.offsetWidth; bar.style.animation = '';
    if (!reduce) { mini.classList.remove('bump'); void mini.offsetWidth; mini.classList.add('bump'); }
    rows.forEach((r, k) => r && r.classList.toggle('now', k === i));
    bubbles.forEach((b, k) => {
      b.classList.toggle('playing', k === i);
      $('use', b).setAttribute('href', k === i ? '#i-pause' : '#i-play');
    });
  }

  let introDone = false;
  async function play(i, from) {
    if (!rows[i]) addRow(i);
    if (introDone) await ghostFly(from, mini.classList.contains('on') ? mini : rows[i], songs[i].t);
    setPlaying(i);
  }

  async function intro() {
    stage.classList.add('go');
    if (reduce) {
      songs.forEach((_, i) => rows[i] || addRow(i));
      bubbles.forEach(b => b.classList.add('sent'));
      setPlaying(0);
      $('#chatHint').classList.add('on');
      introDone = true;
      return;
    }
    await wait(700);
    for (let i = 0; i < songs.length; i++) {
      if (rows[i]) continue;
      const li = addRow(i);
      li.style.visibility = 'hidden';
      await ghostFly(bubbles[i], li, songs[i].t);
      li.style.visibility = '';
      li.style.animation = 'none'; void li.offsetWidth; li.style.animation = '';
      bubbles[i].classList.add('sent');
      await wait(80);
    }
    introDone = true;
    if (current < 0) setPlaying(0);
    $('#chatHint').classList.add('on');
  }

  // The headline sets as soon as the page opens; the relay waits until the chat and phone are on screen.
  setTimeout(() => document.body.classList.add('ready'), 60);
  whenSeen($('.phone', stage), intro, 0.4);

  /* ---------------- phone screens ---------------- */
  function fillTod(node) {
    const vals = [2, 1, 1, 0, 0, 0, 1, 4, 9, 6, 3, 2, 3, 4, 3, 2, 3, 6, 8, 9, 12, 14, 10, 5];
    const max = Math.max(...vals);
    $('.tod', node).innerHTML = vals.map(v => `<i class="${v === max ? 'peak' : ''}" style="height:${Math.max(4, (v / max) * 100)}%"></i>`).join('');
  }
  function screenNode(name) {
    const node = document.getElementById(`scr-${name}`).content.firstElementChild.cloneNode(true);
    if (name === 'stats') fillTod(node);
    return node;
  }
  function mount(phone, name) {
    const screen = $('[data-mount]', phone);
    if (screen.dataset.current === name) return;
    screen.dataset.current = name;
    const node = screenNode(name);
    $$(':scope > .scr', screen).forEach(old => {
      old.classList.remove('is-on');
      old.classList.add('is-off');
      setTimeout(() => old.remove(), reduce ? 0 : 450);
    });
    screen.insertBefore(node, $('.tabbar', screen));
    void node.offsetWidth;
    node.classList.add('is-on');
  }

  /* tablists with arrow keys; attr is aria-selected for tabs, aria-expanded for the accordion */
  function tablist(tabs, onSelect, attr = 'aria-selected', first = 0) {
    function select(i, user) {
      tabs.forEach((t, k) => {
        t.setAttribute(attr, String(k === i));
        if (attr === 'aria-selected') t.tabIndex = k === i ? 0 : -1;
      });
      onSelect(i, user);
      // in the swipe row on phones, bring a half-hidden card fully into view
      if (user && tabs[i].closest('.steps, .reel')) {
        const row = tabs[i].closest('.steps, .reel');
        if (row.scrollWidth > row.clientWidth) {
          const card = tabs[i].closest('li') || tabs[i];
          row.scrollTo({ left: card.offsetLeft - parseFloat(getComputedStyle(row).paddingLeft), behavior: reduce ? 'auto' : 'smooth' });
        }
      }
    }
    tabs.forEach((t, i) => {
      t.addEventListener('click', () => select(i, true));
      t.addEventListener('keydown', e => {
        const k = e.key;
        let n = null;
        if (k === 'ArrowDown' || k === 'ArrowRight') n = (i + 1) % tabs.length;
        if (k === 'ArrowUp' || k === 'ArrowLeft') n = (i - 1 + tabs.length) % tabs.length;
        if (k === 'Home') n = 0;
        if (k === 'End') n = tabs.length - 1;
        if (n !== null) { e.preventDefault(); select(n, true); tabs[n].focus(); }
      });
    });
    select(first, false);
  }

  /* getting started */
  const stepTabs = $$('.steps [role="tab"]');
  const phoneStart = $('#phone-start');
  tablist(stepTabs, i => mount(phoneStart, stepTabs[i].dataset.screen));

  /* ---------------- music features ---------------- */
  const groups = [
    { name: 'Your library', c: '#1ED760', screen: 'home',
      intro: 'Songs from your chats, arranged the way a music app should arrange them.',
      items: [
        ['Home', 'Shortcuts, Jump back in, Daily Mixes, Discover, your artists and Forgotten favourites, with an All / Mixes / Artists filter.'],
        ['Languages and moods', 'Browse tiles that group songs by language and mood, each with its own page.'],
        ['Search', 'Find songs, artists and groups across every chat you added.'],
        ['Your Library', 'Playlists and artists in the order you last used them, with filters.'],
        ['Playlists and Liked Songs', 'Create playlists and add songs from Suggested, Recent, Liked or All.'],
        ['Artists', 'Artist pages, sorted A–Z, by most songs or most played. Follow the ones you like.'],
        ['Chat pages', 'Every song from one chat on a single page.'],
        ['Song details', 'Album, release date, genre and artwork, looked up on iTunes if you turn it on.'],
      ] },
    { name: 'Now Playing', c: '#F7E04B', screen: 'nowplaying',
      intro: 'The player, the lock screen and everything around the song itself.',
      items: [
        ['Streams while downloading', 'A song starts playing as its file downloads from Telegram, or plays from the offline copy.'],
        ['Synced lyrics', 'Lyrics from LRCLIB move with the song. Open them full screen and tap a line to jump there.'],
        ['Background playback', 'Notification and lock-screen controls, like any music app.'],
        ['Song and artist radio', 'Start a radio from a song or an artist, and keep going with similar songs when the queue ends.'],
        ['Pick up where you left off', 'The queue, song and second come back after Relay is closed or the phone restarts. A headset or car can restart it.'],
        ['Song menu', 'Play next, add to queue, add to a playlist, download, go to radio or to the artist.'],
      ] },
    { name: 'Smart Shuffle', c: '#FF8AC8', screen: 'shuffle',
      intro: 'A third setting on the shuffle button that slips in songs you might like.',
      items: [
        ['Recommendations every three songs', 'Marked with ✨. Add them to the list for good, or hide them.'],
        ['Refresh', 'Swap the suggestions for new ones.'],
        ['An order that suits you', 'Songs you like come up more often, and the same artist is spread out.'],
        ['Learns from you', 'Songs you skip and songs you finish change what comes next.'],
      ] },
    { name: 'Timers and calls', c: '#9CF0E1', screen: 'sleep',
      intro: 'Small controls for falling asleep, podcasts and phone calls.',
      items: [
        ['Sleep timer', '5, 10, 15, 30 or 45 minutes, an hour, the end of this song, or a custom 1–720 minutes. The music fades out.'],
        ['Playback speed', '0.5× to 2×, remembered for each chat, so podcasts keep theirs and music stays at 1×.'],
        ['Stays paused after a call', 'If you pause during a call, the music doesn\'t start again when the call ends.'],
        ['Polite with other sounds', 'Pauses for calls and other apps, gets quieter for navigation, pauses when headphones come out.'],
        ['Stop when swiped away', 'An option to stop the music when you swipe Relay out of recent apps.'],
      ] },
    { name: 'Sound', c: '#FF6437', screen: 'sound',
      intro: 'Shape how it sounds.',
      items: [
        ['Equalizer', 'Your phone\'s presets, or set the bands yourself.'],
        ['Bass boost and volume levelling', 'More low end, and loud and quiet songs brought closer together.'],
        ['Fades and silence', 'Fade from one song into the next, and skip silent stretches.'],
      ] },
    { name: 'Offline', c: '#5FA8E8', screen: 'downloads',
      intro: 'For flights, bad networks and saving data.',
      items: [
        ['Download songs', 'Save any song for offline play and find them all in Downloaded.'],
        ['Keep a playlist offline', 'Turn on Download for a playlist or Liked Songs, and songs you add later download too.'],
        ['Wi-Fi only', 'Downloads can wait for Wi-Fi. Clear the streaming cache or remove all downloads in Settings.'],
      ] },
    { name: 'Your stats', c: '#B49BC8', screen: 'stats',
      intro: 'Your listening, counted on your phone.',
      items: [
        ['Minutes and plays', 'With top songs and top artists.'],
        ['When you listen', 'By time of day, day of the week and month.'],
        ['Any period', 'This month, last month, this year or all time.'],
        ['Easy to reach', 'From your profile, or by long-pressing the app icon. Clearing listening history clears it too.'],
      ] },
    { name: 'Around your phone', c: '#F7E04B', screen: 'connect',
      intro: 'Relay outside the app: speakers, cars, TVs, voice and the home screen.',
      items: [
        ['Pick the output', 'Phone speaker, Bluetooth, wired or USB, and other Relay devices on your account.'],
        ['TV, Chromecast or speaker', 'Send this song, or the whole queue as a playlist, through a cast app. The phone pauses.'],
        ['Android Auto', 'Browse recently played, Liked Songs, playlists, mixes, downloads and search from the car screen.'],
        ['Voice', '"Hey Google, play … on Relay" for a song, artist, playlist or Liked Songs, also from headset and car buttons.'],
        ['Quick Settings, widget, shortcuts', 'Play/pause and next tiles, a home-screen widget, and long-press shortcuts on the app icon.'],
        ['Any screen size', 'Phones, sideways, foldables and tablets, where the tabs move to a rail on the left.'],
      ] },
    { name: 'Sync and sharing', c: '#9CF0E1', screen: 'sync',
      intro: 'Your likes and playlists, wherever you sign in.',
      items: [
        ['Sync through Saved Messages', 'Likes, playlists and followed artists are kept in your own Saved Messages and shared by every Relay on the account.'],
        ['Import playlists', 'Bring CSV playlists from Exportify or TuneMyMusic. Relay matches them to songs in your chats.'],
        ['Share a playlist', 'Send any playlist as a CSV file.'],
        ['Privacy', 'Clear listening history or sign out at any time. Your profile name and picture stay inside Relay.'],
      ] },
  ];

  const featTabs = $('#featTabs');
  const featDetail = $('#featDetail');
  const phoneFeat = $('#phone-feat');
  const featButtons = groups.map((g, i) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'q-item';
    b.id = `fg-${i}`;
    b.setAttribute('aria-controls', 'featDetail');
    b.style.setProperty('--c', g.c);
    b.innerHTML = `<span class="q-sw"></span><span class="q-name">${g.name}</span><span class="q-count">${g.items.length}</span>`;
    featTabs.appendChild(b);
    return b;
  });
  tablist(featButtons, i => {
    const g = groups[i];
    featButtons[i].after(featDetail); // the details open right under the chosen group
    featDetail.style.setProperty('--c', g.c);
    featDetail.setAttribute('aria-labelledby', `fg-${i}`);
    featDetail.innerHTML = `<p>${g.intro}</p><ul class="feat-list">${
      g.items.map(([t, d], k) => `<li style="animation-delay:${k * 40}ms"><b>${t}</b><span>${d}</span></li>`).join('')}</ul>`;
    mount(phoneFeat, g.screen);
  }, 'aria-expanded');

  /* ---------------- movies: the Music / Movies switch ---------------- */
  const reelItems = [
    ['movies', 'Movie Home', 'Films and series found in your chats, with clean titles and episodes in order. A featured film, rows, See all, search and My List.'],
    ['mv-details', 'Details and ratings', 'Plots and ratings from TMDB and OMDb. If Relay picks the wrong film, Wrong match lets you search for the right one.'],
    ['mv-player', 'The player', 'Gestures, subtitles from a file or the chat, skip intro and a next-episode countdown. Or open it in VLC or MX Player, or cast it to a TV.'],
    ['mv-viewers', 'Who\'s watching?', 'Everyone who watches on the phone gets their own Continue watching and My List.'],
    ['mv-settings', 'Downloads and sync', 'Download films, let smart downloads fetch the next episode on Wi-Fi, and resume on your other devices through Saved Messages. Likely films start faster because Relay loads their first minutes early.'],
  ];
  const reel = $('#reel');
  const phoneMv = $('#phone-movies');
  const musicLayer = $('[data-layer="music"]', phoneMv);
  const moviesLayer = $('[data-layer="movies"]', phoneMv);
  const modeBtn = $('#modeBtn');
  musicLayer.querySelector('.scr').replaceWith(Object.assign(screenNode('home'), { className: 'scr scr-home is-on' }));

  let mode = 'music';
  let switching = Promise.resolve();
  function setMode(next) {
    if (next === mode) return switching;
    mode = next;
    const top = next === 'movies' ? moviesLayer : musicLayer;
    const under = next === 'movies' ? musicLayer : moviesLayer;
    // the new side grows out of the tab that leads to it, as in the app
    const tab = $('.mode-tab', under).getBoundingClientRect();
    const box = phoneMv.querySelector('.phone-screen').getBoundingClientRect();
    const x = ((tab.left + tab.width / 2 - box.left) / box.width) * 100;
    const y = ((tab.top + tab.height / 2 - box.top) / box.height) * 100;
    modeBtn.textContent = next === 'movies' ? 'Switch to Music' : 'Switch to Movies';
    modeBtn.setAttribute('aria-pressed', String(next === 'movies'));
    top.classList.remove('hidden');
    top.classList.add('top');
    under.classList.remove('top');
    if (reduce) { under.classList.add('hidden'); return (switching = Promise.resolve()); }
    const anim = top.animate(
      [{ clipPath: `circle(0% at ${x}% ${y}%)` }, { clipPath: `circle(150% at ${x}% ${y}%)` }],
      { duration: 620, easing: 'cubic-bezier(.4,0,.2,1)' });
    switching = anim.finished.then(() => { if (mode === next) under.classList.add('hidden'); }, () => {});
    return switching;
  }
  moviesLayer.classList.add('hidden');
  modeBtn.addEventListener('click', () => setMode(mode === 'movies' ? 'music' : 'movies'));

  const reelButtons = reelItems.map(([screen, title, text], i) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.setAttribute('role', 'tab');
    b.id = `mv-${i}`;
    b.setAttribute('aria-controls', 'phone-movies');
    b.innerHTML = `<span><b>${title}</b><span>${text}</span></span>`;
    reel.appendChild(b);
    return b;
  });
  tablist(reelButtons, (i, user) => {
    mount(phoneMv, reelItems[i][0]);
    if (user) setMode('movies');
  });
  // the first time the phone is on screen, flip it to Movies the way the app does
  whenSeen(phoneMv, () => setTimeout(() => setMode('movies'), reduce ? 0 : 500), 0.6);

  /* ---------------- how-to ---------------- */
  const howto = [
    ['Music stops when the screen turns off', 'Some phones close apps in the background to save battery. Relay checks for this and shows a card on Home when something is in the way.', ['Open the card on Home.', 'Turn off battery optimisation for Relay.', 'Follow the steps for your phone maker\'s own settings, if shown.']],
    ['Stop the music at the end of a song', 'The sleep timer can wait for the current song to finish.', ['Open Now Playing.', 'Open the sleep timer.', 'Choose End of this song, a set time, or Custom for 1–720 minutes. The music fades out.']],
    ['Listen to a podcast faster', 'Speed is remembered for each chat, so a podcast chat keeps its speed and music stays normal.', ['Play something from the podcast chat.', 'Open playback speed on Now Playing.', 'Pick 0.5× to 2×.']],
    ['Keep a playlist for offline', 'A downloaded playlist stays downloaded, including songs you add later.', ['Open the playlist or Liked Songs.', 'Turn on Download.', 'To save mobile data, turn on Wi-Fi only in Settings.']],
    ['Bring playlists from another app', 'Relay imports CSV files and finds each song in your chats.', ['Export your playlist as CSV with Exportify or TuneMyMusic.', 'In Relay, choose Import and pick the file.', 'Songs that are in your chats are matched and added.']],
    ['The same likes on two devices', 'Sync keeps likes, playlists and followed artists in your Telegram Saved Messages.', ['Sign in to the same Telegram account on both.', 'Turn on Sync in Settings on each device.']],
    ['Play in the car', 'Relay works with Android Auto and with voice.', ['Connect your phone to the car.', 'Open Relay on the car screen to browse recents, Liked Songs, playlists, mixes and downloads.', 'Or say "Hey Google, play … on Relay".']],
    ['Play on a TV or speaker', 'Relay hands the song, or the whole queue, to a cast app on your phone.', ['Open Now Playing, then Connect.', 'Choose TV or speaker.', 'Pick the device in the cast app. Relay pauses on the phone.']],
    ['Control music without opening Relay', 'Several shortcuts work from outside the app.', ['Long-press the app icon for Liked Songs, Smart Shuffle of your likes, Downloads, Search and Your stats.', 'Add the play/pause and next tiles to Quick Settings.', 'Add the Relay widget to your home screen.']],
    ['Watch films from your chats', 'Movies is the other side of Relay, on the same account.', ['Tap Movies in the tab bar. Tap Music to come back.', 'Films and series from your sources appear on Movie Home.', 'If none show, open Movie settings and choose Find movies again.'], true],
    ['Fix a film that shows the wrong poster', 'Relay guesses each film from its file name. When it guesses wrong:', ['Open the film.', 'Choose Wrong match.', 'Search for the right title and pick it.'], true],
    ['Share the phone with family', 'Viewers keep everyone\'s Continue watching and My List apart.', ['Open Movie settings, then Viewers.', 'Add someone else who watches on this phone.', 'Pick who\'s watching when Movies opens.'], true],
  ];
  $('#howto').innerHTML = howto.map(([q, a, steps, mv]) =>
    `<details${mv ? ' class="mv"' : ''}><summary>${q}</summary><div class="ans"><div class="ans-in"><p>${a}</p><ol>${steps.map(s => `<li>${s}</li>`).join('')}</ol></div></div></details>`
  ).join('');
  $$('#howto details').forEach(d => {
    const sum = $('summary', d), ans = $('.ans', d);
    sum.addEventListener('click', e => {
      if (reduce) return;
      e.preventDefault();
      if (d.open) {
        const h = ans.offsetHeight;
        ans.animate([{ height: h + 'px', opacity: 1 }, { height: '0px', opacity: 0 }], { duration: 260, easing: 'cubic-bezier(.2,.8,.2,1)' })
          .finished.then(() => { d.open = false; });
      } else {
        d.open = true;
        const h = ans.offsetHeight;
        ans.animate([{ height: '0px', opacity: 0 }, { height: h + 'px', opacity: 1 }], { duration: 320, easing: 'cubic-bezier(.2,.8,.2,1)' });
      }
    });
  });

  /* ---------------- reveal sections as they scroll in ---------------- */
  const revealGroups = [
    ...$$('.section-head').map(el => [el]),
    $$('.steps > li'),
    $$('.phone-col'),
    [featTabs],
    reelButtons,
    $$('#howto details'),
    $$('.plat'),
    [$('.foot')],
  ];
  const revealIO = 'IntersectionObserver' in window && !reduce
    ? new IntersectionObserver(entries => entries.forEach(e => {
        if (e.isIntersecting) { e.target.classList.add('in'); revealIO.unobserve(e.target); }
      }), { rootMargin: '0px 0px -8% 0px', threshold: 0.08 })
    : null;
  if (revealIO) {
    revealGroups.forEach(group => group.forEach((el, k) => {
      el.classList.add('reveal');
      el.style.setProperty('--d', `${Math.min(k, 6) * 70}ms`);
      revealIO.observe(el);
    }));
  }

  /* ---------------- nav ---------------- */
  const nav = $('.nav');
  const menuBtn = $('.menu-btn');
  const onScroll = () => nav.classList.toggle('scrolled', scrollY > 8);
  addEventListener('scroll', onScroll, { passive: true });
  onScroll();
  const closeMenu = () => { nav.classList.remove('open'); menuBtn.setAttribute('aria-expanded', 'false'); };
  menuBtn.addEventListener('click', () => {
    const open = !nav.classList.contains('open');
    nav.classList.toggle('open', open);
    menuBtn.setAttribute('aria-expanded', String(open));
  });
  $$('#navList a').forEach(a => a.addEventListener('click', closeMenu));
  addEventListener('keydown', e => { if (e.key === 'Escape' && nav.classList.contains('open')) { closeMenu(); menuBtn.focus(); } });

  const links = $$('#navList a');
  const io = new IntersectionObserver(entries => {
    entries.forEach(en => {
      if (!en.isIntersecting) return;
      links.forEach(l => l.classList.toggle('active', l.getAttribute('href') === '#' + en.target.id));
    });
  }, { rootMargin: '-45% 0px -50% 0px' });
  ['start', 'features', 'movies', 'using', 'platforms', 'top'].forEach(id => io.observe(document.getElementById(id)));
})();
