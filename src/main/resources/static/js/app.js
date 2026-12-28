/* 红果短剧 · 服务端模拟演示 前端（原生 JS，无第三方依赖） */
(function () {
  'use strict';

  var app = document.getElementById('app');
  var toastEl = document.getElementById('toast');
  var userbox = document.getElementById('userbox');
  var footMeta = document.getElementById('footMeta');
  var nav = document.getElementById('nav');

  var dispose = null;          // 当前视图的清理函数（停止播放器等）
  var loginState = { loggedIn: false };
  var meCache = null;          // 登录后的 /api/me 结果
  var healthCache = null;

  // ==================== 工具函数 ====================

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function fmtCount(n) {
    if (n == null) return '';
    n = Number(n);
    if (n >= 100000000) return (n / 100000000).toFixed(1) + '亿';
    if (n >= 10000) return (n / 10000).toFixed(1) + '万';
    return String(n);
  }

  function fmtDuration(sec) {
    if (sec == null) return '';
    sec = Number(sec);
    var m = Math.floor(sec / 60);
    var s = sec % 60;
    return m + ':' + (s < 10 ? '0' : '') + s;
  }

  var toastTimer = null;
  function toast(msg, ms) {
    toastEl.textContent = msg;
    toastEl.classList.add('show');
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toastEl.classList.remove('show'); }, ms || 2600);
  }

  async function api(path, params, opts) {
    opts = opts || {};
    var u = new URL(path, location.origin);
    if (params) {
      Object.keys(params).forEach(function (k) {
        var v = params[k];
        if (v !== undefined && v !== null && v !== '') u.searchParams.set(k, v);
      });
    }
    var init = { headers: { 'Accept': 'application/json' } };
    if (opts.body !== undefined) {
      init.method = 'POST';
      init.headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(opts.body);
    }
    var r;
    try {
      r = await fetch(u, init);
    } catch (e) {
      throw new Error('网络异常：无法连接服务端（' + (e && e.message ? e.message : e) + '）');
    }
    var text = await r.text();
    var data;
    try {
      data = JSON.parse(text);
    } catch (e) {
      throw new Error('服务端返回非 JSON（HTTP ' + r.status + '）');
    }
    if (!r.ok) {
      throw new Error(data.message || data.description || ('HTTP ' + r.status));
    }
    if (data.ok === false || (typeof data.code === 'number' && data.code !== 0)) {
      throw new Error(data.description || data.message || ('业务失败 code=' + data.code));
    }
    return data;
  }

  // ---------- 登录态 ----------

  async function refreshLogin() {
    try {
      var s = await api('/api/login/status');
      loginState = s || { loggedIn: false };
      meCache = null;
      if (loginState.loggedIn) {
        try { meCache = await api('/api/me'); } catch (e) { meCache = null; }
      }
    } catch (e) {
      loginState = { loggedIn: false };
    }
    renderUserbox();
    return loginState;
  }

  function renderUserbox() {
    if (loginState.loggedIn) {
      var nick = meCache && meCache.nickname ? meCache.nickname : '已登录';
      var av = meCache && meCache.avatarUrl ? meCache.avatarUrl : '';
      userbox.innerHTML =
        (av ? '<img class="u-avatar" src="' + esc(av) + '" alt="" onerror="this.style.visibility=\'hidden\'">' : '') +
        '<a class="u-name" href="#/me" title="' + esc(nick) + '">' + esc(nick) + '</a>' +
        '<button class="btn btn-sm btn-ghost" id="ubLogout">退出</button>';
      var b = document.getElementById('ubLogout');
      if (b) {
        b.addEventListener('click', async function () {
          try { await api('/api/login/logout', null, { body: {} }); } catch (e) { /* 忽略 */ }
          await refreshLogin();
          toast('已退出登录');
          route();
        });
      }
    } else {
      userbox.innerHTML = '<span class="u-guest">游客</span><a class="btn btn-sm btn-primary" href="#/login">登录</a>';
    }
  }

  // ==================== 卡片 / 列表复用 ====================

  function cardHtml(it) {
    var sid = it.seriesId || it.series_id || '';
    var cover = it.cover || '';
    var badges = '';
    if (it.rank != null) badges += '<span class="badge rank">No.' + esc(it.rank) + '</span>';
    else if (it.score) badges += '<span class="badge">' + esc(it.score) + '</span>';
    var sub = '';
    if (it.episodeCnt || it.episode_cnt) sub += '<span>全 ' + esc(it.episodeCnt || it.episode_cnt) + ' 集</span>';
    if (it.playCnt != null) sub += '<span>' + fmtCount(it.playCnt) + ' 播放</span>';
    return '<a class="card" href="#/drama/' + encodeURIComponent(sid) + '" title="' + esc(it.title) + '">' +
      '<div class="card-cover">' +
      (cover ? '<img src="' + esc(cover) + '" alt="" loading="lazy" onerror="this.style.display=\'none\'">' : '') +
      '<span class="cv-fallback">' + esc(it.title || '暂无封面') + '</span>' + badges +
      '</div>' +
      '<div class="card-body">' +
      '<div class="card-title">' + esc(it.title) + '</div>' +
      '<div class="card-sub">' + sub + '</div>' +
      '</div></a>';
  }

  function gridHtml(items) {
    if (!items || !items.length) {
      return '<div class="empty"><div class="big">🍿</div>这里暂时没有内容，换个筛选条件试试～</div>';
    }
    return '<div class="grid">' + items.map(cardHtml).join('') + '</div>';
  }

  // ==================== 本地最近观看 ====================

  var RECENT_KEY = 'hg_recent_v1';

  function loadRecent() {
    try {
      var arr = JSON.parse(localStorage.getItem(RECENT_KEY) || '[]');
      return Array.isArray(arr) ? arr : [];
    } catch (e) { return []; }
  }

  function saveRecent(entry) {
    try {
      var arr = loadRecent().filter(function (x) { return x.seriesId !== entry.seriesId; });
      arr.unshift(entry);
      localStorage.setItem(RECENT_KEY, JSON.stringify(arr.slice(0, 12)));
    } catch (e) { /* 存储不可用时忽略 */ }
  }

  function recentStripHtml() {
    var arr = loadRecent();
    if (!arr.length) return '';
    return '<section class="recent-block" style="margin-bottom:22px">' +
      '<div class="page-head" style="margin-bottom:10px"><h1 style="font-size:16px">继续观看</h1>' +
      '<span class="sub">仅保存在本机浏览器</span></div>' +
      '<div class="recent-row">' + arr.map(function (r) {
        return '<a class="recent-card" href="#/drama/' + encodeURIComponent(r.seriesId) + '" title="' + esc(r.title) + '">' +
          '<div class="rc-cover">' + (r.cover ? '<img src="' + esc(r.cover) + '" alt="" loading="lazy" onerror="this.style.display=\'none\'">' : '') + '</div>' +
          '<div class="rc-title">' + esc(r.title) + '</div>' +
          '<div class="rc-ep">第 ' + esc((r.index || 0) + 1) + ' 集</div>' +
          '</a>';
      }).join('') + '</div></section>';
  }

  // ==================== 视图：推荐（首页） ====================

  async function viewHome() {
    app.innerHTML = '<div class="loading-block">正在加载推荐内容…</div>';
    var st = { sort: 'default', theme: 'all', offset: 0, limit: 18 };
    var filters = null;
    try { filters = await api('/api/recommend/filters'); } catch (e) { /* 用内置列表兜底 */ }
    var themes = (filters && filters.theme) || ['all', '逆袭', '甜宠', '悬疑', '玄幻', '成长', '虐恋', '都市'];
    var sorts = [
      { id: 'default', name: '默认' }, { id: 'hot', name: '最热' },
      { id: 'score', name: '评分' }, { id: 'episodes', name: '集数' }, { id: 'newest', name: '最新' }
    ];
    var themeName = function (t) { return t === 'all' ? '全部' : t; };

    app.innerHTML =
      '<div class="page-head"><h1>推荐</h1>' +
      '<div class="sub">数据源：红果书城首页信息流 /reading/bookapi/bookmall/tab/v（未签名直连）</div></div>' +
      recentStripHtml() +
      '<div class="toolbar">' +
      '  <div class="sort"><span class="sub">排序</span><select id="sortSel">' +
      sorts.map(function (s) { return '<option value="' + s.id + '">' + s.name + '</option>'; }).join('') +
      '  </select></div>' +
      '  <div class="chips" id="themeChips">' +
      themes.map(function (t) { return '<button class="chip' + (t === 'all' ? ' active' : '') + '" data-theme="' + esc(t) + '">' + esc(themeName(t)) + '</button>'; }).join('') +
      '  </div></div>' +
      '<div id="homeGrid">' + gridHtml([]) + '</div>' +
      '<div style="text-align:center;margin-top:22px"><button id="moreBtn" class="btn">加载更多</button></div>';

    var gridEl = document.getElementById('homeGrid');
    var moreBtn = document.getElementById('moreBtn');
    var sortSel = document.getElementById('sortSel');
    var all = [];

    async function load(reset) {
      if (reset) { st.offset = 0; all = []; }
      moreBtn.disabled = true;
      moreBtn.textContent = '加载中…';
      try {
        var data = await api('/api/recommend', {
          sort: st.sort, theme: st.theme, offset: st.offset, limit: st.limit
        });
        var items = data.items || [];
        all = all.concat(items);
        gridEl.innerHTML = gridHtml(all);
        st.offset += items.length;
        moreBtn.style.display = data.hasMore === false ? 'none' : '';
        moreBtn.disabled = false;
        moreBtn.textContent = '加载更多';
      } catch (e) {
        moreBtn.disabled = false;
        moreBtn.textContent = '重试';
        toast('加载推荐失败：' + e.message);
        if (!all.length) gridEl.innerHTML = '<div class="error-block"><div class="big">😵</div>' + esc(e.message) + '</div>';
      }
    }

    sortSel.addEventListener('change', function () { st.sort = sortSel.value; load(true); });
    document.getElementById('themeChips').addEventListener('click', function (ev) {
      var b = ev.target.closest('.chip');
      if (!b) return;
      st.theme = b.getAttribute('data-theme');
      Array.prototype.forEach.call(this.querySelectorAll('.chip'), function (c) { c.classList.toggle('active', c === b); });
      load(true);
    });
    moreBtn.addEventListener('click', function () { load(false); });

    await load(true);
  }

  // ==================== 视图：榜单 ====================

  async function viewRank() {
    app.innerHTML = '<div class="loading-block">正在加载榜单…</div>';
    try {
      var data = await api('/api/rank', { board: 'recommend', limit: 30 });
      var items = data.items || [];
      var meta = data.extra || {};
      app.innerHTML =
        '<div class="page-head"><h1>榜单</h1>' +
        '<div class="sub">' + esc(meta.cellName || '红果书城榜单') + (meta.recommendText ? ' · ' + esc(meta.recommendText) : '') +
        ' · /reading/bookapi/bookmall/cell/change/v</div></div>' +
        (items.length ? '<div class="rank-list">' + items.map(function (it) {
          return '<a class="rank-row" href="#/drama/' + encodeURIComponent(it.seriesId || '') + '">' +
            '<div class="no' + (it.rank <= 3 ? ' top' : '') + '">' + esc(it.rank) + '</div>' +
            (it.cover ? '<img class="thumb" src="' + esc(it.cover) + '" alt="" loading="lazy" onerror="this.style.visibility=\'hidden\'">' : '') +
            '<div class="info"><h3>' + esc(it.title) + '</h3>' +
            '<p>' + esc(it.desc || it.subTitle || '') + '</p></div>' +
            '<div class="stats">' + (it.score ? '<b>' + esc(it.score) + '</b>' : '') +
            (it.playCnt != null ? fmtCount(it.playCnt) + ' 播放' : '') + '</div>' +
            '</a>';
        }).join('') + '</div>'
        : '<div class="empty"><div class="big">📉</div>榜单暂无数据</div>');
    } catch (e) {
      app.innerHTML = '<div class="error-block"><div class="big">😵</div>榜单加载失败：' + esc(e.message) + '</div>';
    }
  }

  // ==================== 视图：搜索 ====================

  async function viewSearch(query) {
    var q = query.get('q') || '';
    app.innerHTML =
      '<div class="page-head"><h1>搜索</h1><div class="sub">短剧名称 / 关键词，数据源 /reading/bookapi/search/suggest/v（纯算法 V5 签名）</div></div>' +
      '<form class="searchbar" id="searchForm"><input id="searchInput" type="search" placeholder="搜你想看的短剧，例如：双面、逆袭、甜宠…" value="' + esc(q) + '" autocomplete="off"><button class="btn btn-primary" type="submit">搜索</button></form>' +
      '<div id="searchBody"></div>';
    document.getElementById('searchForm').addEventListener('submit', function (ev) {
      ev.preventDefault();
      var v = document.getElementById('searchInput').value.trim();
      if (!v) { toast('请输入搜索关键词'); return; }
      location.hash = '#/search?q=' + encodeURIComponent(v);
    });
    var body = document.getElementById('searchBody');
    if (!q) {
      body.innerHTML = '<div class="empty"><div class="big">🔍</div>输入关键词开始搜索吧～</div>';
      return;
    }
    body.innerHTML = '<div class="loading-block">正在搜索「' + esc(q) + '」…</div>';
    try {
      var data = await api('/api/search', { q: q, limit: 24 });
      var kws = data.keywords || [];
      body.innerHTML =
        (kws.length ? '<div class="kw-title">相关搜索</div><div class="chips" style="margin-bottom:16px">' +
          kws.slice(0, 12).map(function (k) { return '<a class="chip" href="#/search?q=' + encodeURIComponent(k) + '">' + esc(k) + '</a>'; }).join('') + '</div>' : '') +
        '<div class="kw-title">共找到 ' + (data.count || 0) + ' 个结果（来源：' + esc(data.source || '') + '）</div>' +
        gridHtml(data.items || []);
    } catch (e) {
      body.innerHTML = '<div class="error-block"><div class="big">😵</div>搜索失败：' + esc(e.message) + '</div>';
    }
  }

  // ==================== 视图：剧集详情 + 在线观看 ====================

  async function viewDrama(seriesId) {
    app.innerHTML = '<div class="loading-block">正在加载剧集信息…</div>';
    var pl;
    try {
      pl = await api('/api/playlist', { seriesId: seriesId, limit: 200 });
    } catch (e) {
      app.innerHTML = '<div class="back-link"><a href="#/home">← 返回推荐</a></div>' +
        '<div class="error-block"><div class="big">😵</div>剧集加载失败：' + esc(e.message) + '</div>';
      return;
    }
    var eps = pl.episodes || [];
    if (!eps.length) {
      app.innerHTML = '<div class="back-link"><a href="#/home">← 返回推荐</a></div>' +
        '<div class="empty"><div class="big">🎬</div>该剧暂无可播放剧集</div>';
      return;
    }

    var cover = pl.cover || '';
    var done = {};   // 本会话已播放过的集索引
    try {
      JSON.parse(sessionStorage.getItem('hg_played_' + seriesId) || '{}');
    } catch (e) { /* ignore */ }

    app.innerHTML =
      '<a class="back-link" href="javascript:history.back()">← 返回</a>' +
      '<div class="detail-top">' +
      '  <div class="player-wrap">' +
      '    <div class="player" id="playerBox">' +
      '      <video id="video" controls playsinline preload="none" poster="' + esc(cover) + '"></video>' +
      '      <div class="player-poster" id="poster" style="' + (cover ? 'background-image:url(' + JSON.stringify(cover).slice(1, -1) + ')' : '') + '"></div>' +
      '      <button class="player-cta" id="playCta" type="button">' +
      '        <span class="big">▶</span><span>点击播放第 1 集</span>' +
      '      </button>' +
      '      <div class="player-hint" id="playerHint" style="display:none"></div>' +
      '    </div>' +
      '    <div class="player-bar">' +
      '      <span>第 <b id="curEp">1</b> / ' + eps.length + ' 集</span>' +
      '      <button class="btn btn-sm" id="prevBtn">上一集</button>' +
      '      <button class="btn btn-sm" id="nextBtn">下一集</button>' +
      '      <label><input type="checkbox" id="autoNext" checked> 自动连播</label>' +
      '      <span class="grow"></span>' +
      '      <span id="playStatus"></span>' +
      '    </div>' +
      '  </div>' +
      '  <aside class="detail-side">' +
      '    <img class="cover" src="' + esc(cover) + '" alt="" onerror="this.style.visibility=\'hidden\'">' +
      '    <h1>' + esc(pl.title || '未命名短剧') + '</h1>' +
      '    <div class="meta-line">' +
      (pl.episodeCnt ? '<span>共 ' + esc(pl.episodeCnt) + ' 集</span>' : '') +
      (pl.playCnt != null ? '<span>' + fmtCount(pl.playCnt) + ' 播放</span>' : '') +
      (pl.score ? '<span class="tag">评分 ' + esc(pl.score) + '</span>' : '') +
      '    </div>' +
      '    <div class="intro">' + esc(pl.intro || '暂无简介') + '</div>' +
      '    <div class="login-hint" id="loginHint"></div>' +
      '  </aside>' +
      '</div>' +
      '<section class="episodes"><h2>选集 <small>共 ' + eps.length + ' 集 · 点击集数即可切换</small></h2>' +
      '<div class="ep-grid" id="epGrid">' +
      eps.map(function (e, i) {
        return '<button class="ep-btn" data-i="' + i + '" title="' + esc('第 ' + (i + 1) + ' 集 · ' + fmtDuration(e.duration)) + '">' + (i + 1) + '</button>';
      }).join('') +
      '</div></section>';

    var video = document.getElementById('video');
    var poster = document.getElementById('poster');
    var cta = document.getElementById('playCta');
    var hint = document.getElementById('playerHint');
    var curEp = document.getElementById('curEp');
    var status = document.getElementById('playStatus');
    var epGrid = document.getElementById('epGrid');
    var autoNext = document.getElementById('autoNext');
    var prevBtn = document.getElementById('prevBtn');
    var nextBtn = document.getElementById('nextBtn');

    var current = -1;
    var trackCache = {};

    function setHint(text) {
      if (text) { hint.textContent = text; hint.style.display = ''; }
      else { hint.style.display = 'none'; }
    }

    function markEpisode() {
      Array.prototype.forEach.call(epGrid.children, function (b) {
        var i = Number(b.getAttribute('data-i'));
        b.classList.toggle('active', i === current);
        b.classList.toggle('played', !!done[i] && i !== current);
      });
      var act = epGrid.querySelector('.ep-btn.active');
      if (act && act.scrollIntoView) {
        try { act.scrollIntoView({ block: 'nearest' }); } catch (e) { /* ignore */ }
      }
      curEp.textContent = String(current + 1);
    }

    async function playEpisode(i, fromUser) {
      if (i < 0 || i >= eps.length) return;
      current = i;
      markEpisode();
      cta.style.display = 'none';
      poster.style.display = 'none';
      status.textContent = '正在获取播放地址…';
      setHint('');
      try {
        var tr;
        if (trackCache[eps[i].vid]) {
          tr = trackCache[eps[i].vid];
        } else {
          var res = await api('/api/playlist/tracks', { vids: eps[i].vid, limit: 1 });
          tr = (res.tracks || [])[0] || null;
          trackCache[eps[i].vid] = tr;
        }
        var playUrl = tr && (tr.playUrl || tr.mainUrl);
        if (!playUrl) {
          status.textContent = '';
          setHint('这一集暂时没有拿到播放地址，换一集试试～');
          return;
        }
        video.src = '/api/video/stream?url=' + encodeURIComponent(playUrl);
        video.load();
        video.play().catch(function () { /* 自动播放被浏览器拦截时用户可手动点 */ });
        status.textContent = '';
        done[i] = true;
        markEpisode();
        saveRecent({
          seriesId: seriesId, title: pl.title || '', cover: cover,
          vid: eps[i].vid, index: i, ts: Date.now()
        });
      } catch (e) {
        status.textContent = '';
        setHint('获取播放地址失败：' + e.message);
      }
    }

    cta.addEventListener('click', function () { playEpisode(0, true); });
    epGrid.addEventListener('click', function (ev) {
      var b = ev.target.closest('.ep-btn');
      if (!b) return;
      playEpisode(Number(b.getAttribute('data-i')), true);
    });
    prevBtn.addEventListener('click', function () { if (current > 0) playEpisode(current - 1, true); });
    nextBtn.addEventListener('click', function () { if (current < eps.length - 1) playEpisode(current + 1, true); });
    video.addEventListener('ended', function () {
      if (autoNext.checked && current < eps.length - 1) playEpisode(current + 1, false);
    });
    video.addEventListener('error', function () {
      if (video.src) setHint('视频流中断，请重试或切换上一集/下一集');
      status.textContent = '';
    });
    video.addEventListener('playing', function () { setHint(''); });

    // 登录提示
    function paintLoginHint() {
      var el = document.getElementById('loginHint');
      if (!el) return;
      if (loginState.loggedIn) {
        var nick = meCache && meCache.nickname ? meCache.nickname : '已登录用户';
        el.innerHTML = '<span class="dot"></span>已登录：<b>' + esc(nick) + '</b> · 观看记录已保存在本机；' +
          '<a class="link" href="#/me">去我的收藏 / 追更 / 历史 →</a>';
      } else {
        el.innerHTML = '<span class="dot guest"></span>当前为游客观看 · ' +
          '<a class="link" href="#/login">登录后</a>可查看个人中心、我的收藏、追更与浏览历史';
      }
    }
    paintLoginHint();
    refreshLogin().then(paintLoginHint);

    dispose = function () {
      try { video.pause(); video.removeAttribute('src'); video.load(); } catch (e) { /* ignore */ }
    };
  }

  // ==================== 视图：登录 ====================

  async function viewLogin() {
    await refreshLogin();
    if (loginState.loggedIn) {
      app.innerHTML = '<div class="auth-wrap"><div class="auth-card">' +
        '<h1>已登录</h1><p class="sub">当前账号：<b>' + esc((meCache && meCache.nickname) || '已登录用户') + '</b></p>' +
        '<div class="auth-actions"><a class="btn btn-primary" href="#/me">前往个人中心</a>' +
        '<button class="btn" id="logoutBtn">退出登录</button></div></div></div>';
      document.getElementById('logoutBtn').addEventListener('click', async function () {
        try { await api('/api/login/logout', null, { body: {} }); } catch (e) { /* ignore */ }
        await refreshLogin();
        toast('已退出登录');
        location.hash = '#/home';
      });
      return;
    }

    app.innerHTML =
      '<div class="auth-wrap"><div class="auth-card">' +
      '<h1>手机号登录</h1>' +
      '<p class="sub">通过红果 passport 短信验证码登录，登录态只保存在本机服务端</p>' +
      '<div class="field"><label for="mobile">手机号</label>' +
      '<input id="mobile" inputmode="numeric" maxlength="11" placeholder="请输入 11 位手机号" autocomplete="tel"></div>' +
      '<div class="field"><label for="code">验证码</label>' +
      '<div class="code-row"><input id="code" inputmode="numeric" maxlength="8" placeholder="短信验证码" autocomplete="one-time-code">' +
      '<button class="btn" id="sendBtn">获取验证码</button></div></div>' +
      '<div class="form-msg" id="formMsg"></div>' +
      '<div class="auth-actions"><button class="btn btn-primary" id="loginBtn">登录</button></div>' +
      '<div class="auth-note">提示：验证码由服务端直接调用红果 passport 接口发送（/api/login/sms/send），' +
      '请使用你本人手机号；短信通道 60 秒内限发一次。</div>' +
      '</div></div>';

    var mobileEl = document.getElementById('mobile');
    var codeEl = document.getElementById('code');
    var sendBtn = document.getElementById('sendBtn');
    var loginBtn = document.getElementById('loginBtn');
    var msg = document.getElementById('formMsg');
    var countdown = 0;
    var timer = null;

    function setMsg(text, cls) { msg.textContent = text || ''; msg.className = 'form-msg ' + (cls || ''); }

    function startCountdown() {
      countdown = 60;
      sendBtn.disabled = true;
      sendBtn.textContent = countdown + 's 后重发';
      timer = setInterval(function () {
        countdown -= 1;
        if (countdown <= 0) {
          clearInterval(timer); timer = null;
          sendBtn.disabled = false;
          sendBtn.textContent = '重新获取';
        } else {
          sendBtn.textContent = countdown + 's 后重发';
        }
      }, 1000);
    }

    sendBtn.addEventListener('click', async function () {
      var mobile = mobileEl.value.trim();
      if (!/^1[3-9]\d{9}$/.test(mobile)) { setMsg('请输入正确的 11 位手机号', 'err'); return; }
      sendBtn.disabled = true;
      sendBtn.textContent = '发送中…';
      setMsg('');
      try {
        var r = await api('/api/login/sms/send', null, { body: { mobile: mobile } });
        setMsg('验证码已发送至 ' + mobile.slice(0, 3) + '****' + mobile.slice(-4) + '，请查收短信', 'ok');
        startCountdown();
      } catch (e) {
        setMsg('发送失败：' + e.message, 'err');
        sendBtn.disabled = false;
        sendBtn.textContent = '获取验证码';
      }
    });

    loginBtn.addEventListener('click', async function () {
      var mobile = mobileEl.value.trim();
      var code = codeEl.value.trim();
      if (!/^1[3-9]\d{9}$/.test(mobile)) { setMsg('请输入正确的 11 位手机号', 'err'); return; }
      if (!/^\d{4,8}$/.test(code)) { setMsg('请输入短信收到的数字验证码', 'err'); return; }
      loginBtn.disabled = true;
      loginBtn.textContent = '登录中…';
      setMsg('');
      try {
        var r = await api('/api/login/sms/verify', null, { body: { mobile: mobile, code: code } });
        setMsg('登录成功，正在进入个人中心…', 'ok');
        await refreshLogin();
        toast('登录成功 🎉');
        location.hash = '#/me';
      } catch (e) {
        setMsg('登录失败：' + e.message, 'err');
        loginBtn.disabled = false;
        loginBtn.textContent = '登录';
      }
    });

    dispose = function () { if (timer) clearInterval(timer); };
  }

  // ==================== 视图：我的 ====================

  async function viewMe() {
    await refreshLogin();
    if (!loginState.loggedIn) {
      app.innerHTML =
        '<div class="guest-cta"><div class="big">🔐</div>' +
        '<h2>登录后解锁个人中心</h2>' +
        '<p>登录后可查看个人资料、我的收藏、我的追更、浏览历史与钱包资产。</p>' +
        '<a class="btn btn-primary" href="#/login">去登录</a></div>' +
        '<section style="margin-top:30px"><div class="page-head"><h1 style="font-size:17px">最近观看</h1><span class="sub">本机浏览器记录</span></div>' +
        (loadRecent().length ? '<div class="grid">' + loadRecent().map(function (r) {
          return cardHtml({ seriesId: r.seriesId, title: r.title, cover: r.cover });
        }).join('') + '</div>' : '<div class="empty">还没有观看记录，去 <a class="link" href="#/home">推荐页</a> 选一部吧～</div>') +
        '</section>';
      return;
    }

    app.innerHTML = '<div class="loading-block">正在加载个人中心…</div>';
    var me = null, wallet = null, shelf = null;
    try { me = await api('/api/me'); } catch (e) { me = null; }
    try { wallet = await api('/api/wallet'); } catch (e) { wallet = null; }
    try { shelf = await api('/api/bookshelf'); } catch (e) { shelf = null; }

    if (!me) {
      app.innerHTML = '<div class="error-block"><div class="big">😵</div>个人中心加载失败：登录态可能已过期，请重新登录。<div style="margin-top:14px"><a class="btn btn-primary" href="#/login">重新登录</a></div></div>';
      return;
    }

    app.innerHTML =
      '<div class="profile-card">' +
      (me.avatarUrl ? '<img class="avatar" src="' + esc(me.avatarUrl) + '" alt="" onerror="this.style.visibility=\'hidden\'">' : '<div class="avatar"></div>') +
      '<div class="grow"><h1>' + esc(me.nickname || '未设置昵称') + '</h1>' +
      '<div class="ids"><span>红果号：' + esc(me.hongguoId || '-') + '</span><span>UID：' + esc(me.uid || '-') + '</span>' +
      (me.activeDays7d ? '<span>近 7 天活跃 ' + esc(me.activeDays7d) + ' 天</span>' : '') + '</div></div>' +
      '<button class="btn btn-sm" id="meLogout">退出登录</button>' +
      '</div>' +
      '<div class="stats">' +
      '<div class="stat"><b>' + esc(wallet && wallet.totalCoin != null ? wallet.totalCoin : '-') + '</b><span>金币总额</span></div>' +
      '<div class="stat"><b>' + esc(wallet && wallet.coinBalance != null ? wallet.coinBalance : '-') + '</b><span>金币余额</span></div>' +
      '<div class="stat"><b>' + esc(shelf ? shelf.count : '-') + '</b><span>我的收藏</span></div>' +
      '<div class="stat"><b>' + esc(me.vip && me.vip.is_vip === '1' ? 'VIP' : '普通') + '</b><span>会员状态</span></div>' +
      '</div>' +
      '<div class="tabs" id="meTabs">' +
      '<button class="tab-btn active" data-tab="shelf">我的收藏</button>' +
      '<button class="tab-btn" data-tab="subscribe">我的追更</button>' +
      '<button class="tab-btn" data-tab="history">浏览历史</button>' +
      '</div>' +
      '<div id="meBody"></div>';

    document.getElementById('meLogout').addEventListener('click', async function () {
      try { await api('/api/login/logout', null, { body: {} }); } catch (e) { /* ignore */ }
      await refreshLogin();
      toast('已退出登录');
      location.hash = '#/home';
    });

    var meBody = document.getElementById('meBody');
    var tabsEl = document.getElementById('meTabs');

    async function resolveShelf() {
      var items = (shelf && shelf.items) || [];
      if (!items.length) return [];
      var tasks = items.map(async function (it) {
        var sid = it.series_id || it.seriesId;
        try {
          var p = await api('/api/playlist', { seriesId: sid, limit: 1 });
          return { seriesId: sid, title: p.title, cover: p.cover, episodeCnt: p.episodeCnt, playCnt: p.playCnt };
        } catch (e) {
          return { seriesId: sid, title: '短剧 ' + sid };
        }
      });
      return Promise.all(tasks);
    }

    async function renderTab(tab) {
      meBody.innerHTML = '<div class="loading-block">正在加载…</div>';
      try {
        if (tab === 'shelf') {
          var list = await resolveShelf();
          meBody.innerHTML = list.length ? '<div class="grid">' + list.map(cardHtml).join('') + '</div>'
            : '<div class="empty"><div class="big">⭐</div>还没有收藏的短剧</div>';
        } else if (tab === 'subscribe') {
          var d = await api('/api/subscribe', { offset: 0, limit: 30 });
          var arr = d.items || [];
          meBody.innerHTML = arr.length
            ? '<div class="rank-list">' + arr.map(function (it) {
                var sid = it.series_id || it.seriesId || it.book_id || it.id || '';
                var title = it.series_title || it.title || it.book_name || it.name || ('追更 ' + sid);
                return '<a class="rank-row" href="#/drama/' + encodeURIComponent(sid) + '">' +
                  '<div class="info"><h3>' + esc(title) + '</h3><p>' + esc(JSON.stringify(it).slice(0, 120)) + '</p></div></a>';
              }).join('') + '</div>'
            : '<div class="empty"><div class="big">📌</div>还没有追更的短剧（共 ' + esc(d.count || 0) + ' 条）</div>';
        } else {
          var h = await api('/api/history', { offset: 0, limit: 30 });
          var hi = h.items || [];
          meBody.innerHTML = hi.length
            ? '<div class="rank-list">' + hi.map(function (it) {
                var sid = it.series_id || it.seriesId || it.book_id || it.id || '';
                var title = it.series_title || it.title || it.book_name || it.name || ('历史 ' + sid);
                return '<a class="rank-row" href="#/drama/' + encodeURIComponent(sid) + '">' +
                  '<div class="info"><h3>' + esc(title) + '</h3><p>' + esc(JSON.stringify(it).slice(0, 120)) + '</p></div></a>';
              }).join('') + '</div>'
            : '<div class="empty"><div class="big">🕘</div>暂无浏览历史（上游返回 ' + esc(h.total != null ? h.total : 0) + ' 条）</div>';
        }
      } catch (e) {
        meBody.innerHTML = '<div class="error-block"><div class="big">😵</div>' + esc(e.message) + '</div>';
      }
    }

    tabsEl.addEventListener('click', function (ev) {
      var b = ev.target.closest('.tab-btn');
      if (!b) return;
      Array.prototype.forEach.call(tabsEl.children, function (x) { x.classList.toggle('active', x === b); });
      renderTab(b.getAttribute('data-tab'));
    });

    await renderTab('shelf');
  }

  // ==================== 路由 ====================

  function parseHash() {
    var h = location.hash.replace(/^#\/?/, '');
    if (!h) h = 'home';
    var qi = h.indexOf('?');
    var pathPart = qi >= 0 ? h.slice(0, qi) : h;
    var queryPart = qi >= 0 ? h.slice(qi + 1) : '';
    return {
      seg: pathPart.split('/').filter(Boolean),
      query: new URLSearchParams(queryPart)
    };
  }

  function setActiveNav(name) {
    Array.prototype.forEach.call(nav.querySelectorAll('a'), function (a) {
      a.classList.toggle('active', a.getAttribute('data-nav') === name);
    });
  }

  async function route() {
    if (dispose) { try { dispose(); } catch (e) { /* ignore */ } dispose = null; }
    var p = parseHash();
    var first = p.seg[0] || 'home';
    window.scrollTo(0, 0);
    try {
      if (first === 'home' || p.seg.length === 0) { setActiveNav('home'); await viewHome(); }
      else if (first === 'rank') { setActiveNav('rank'); await viewRank(); }
      else if (first === 'search') { setActiveNav('search'); await viewSearch(p.query); }
      else if (first === 'drama') {
        setActiveNav('');
        if (!p.seg[1]) { location.hash = '#/home'; return; }
        await viewDrama(decodeURIComponent(p.seg[1]));
      }
      else if (first === 'login') { setActiveNav(''); await viewLogin(); }
      else if (first === 'me') { setActiveNav('me'); await viewMe(); }
      else { setActiveNav(''); location.hash = '#/home'; }
    } catch (e) {
      app.innerHTML = '<div class="error-block"><div class="big">😵</div>页面出错：' + esc(e && e.message ? e.message : e) + '</div>';
    }
    app.scrollTop = 0;
  }

  // ==================== 启动 ====================

  async function boot() {
    window.addEventListener('hashchange', route);
    refreshLogin();
    try {
      healthCache = await api('/api/health');
      var sig = healthCache.signature || {};
      footMeta.innerHTML = '签名后端 <b>' + esc(healthCache.signBackend || '-') + '</b> · 签名自检 ' +
        (healthCache.signatureValid ? '<span class="ok">通过</span>' : '<span style="color:var(--danger)">失败</span>') +
        ' · X-Medusa ' + esc(sig.medusaRawBytes != null ? sig.medusaRawBytes + 'B' : '-') +
        ' · 登录态 ' + (healthCache.login && healthCache.login.loggedIn ? '<span class="ok">已登录</span>' : '游客') +
        ' · v' + esc((healthCache.profile && healthCache.profile.versionName) || '7.4.9.32');
    } catch (e) {
      footMeta.textContent = '服务状态不可用：' + e.message;
    }
    route();
  }

  boot();
})();
