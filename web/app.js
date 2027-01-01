/* OmniMedia 6.0 网页版：原生 JS，无框架依赖；与 Android 客户端共享统一数据模型。 */
(function () {
  "use strict";

  var PLATFORM_LABELS = { douyin: "抖音", bilibili: "B站", generic: "通用平台" };
  var KIND_LABELS = { note: "图文", video: "视频", audio: "音频" };
  var STATUS_META = {
    queued: ["排队中", "pill-muted"],
    running: ["处理中", "pill-accent"],
    paused: ["已暂停", "pill-warning"],
    completed: ["已完成", "pill-success"],
    failed: ["失败", "pill-danger"],
    cancelled: ["已取消", "pill-muted"],
    skipped: ["已跳过", "pill-muted"],
    downloading: ["下载中", "pill-accent"],
  };

  var state = {
    token: safeStorageGet("omni_token") || "",
    user: null,
    tasks: [],
    selectedId: null,
    detail: null,
    preview: null,
    settings: { concurrency: 2, account_max_pages: 3, download_images: true, download_video: true, download_audio: true },
    authMode: "login",
    polling: false,
    toastTimer: null,
  };

  function $(id) { return document.getElementById(id); }

  function safeStorageGet(key) {
    try { return window.localStorage.getItem(key) || ""; } catch (e) { return ""; }
  }
  function safeStorageSet(key, value) {
    try {
      if (value) { window.localStorage.setItem(key, value); }
      else { window.localStorage.removeItem(key); }
    } catch (e) { /* 隐私模式或无 storage 时忽略 */ }
  }

  function escapeHtml(value) {
    return String(value == null ? "" : value)
      .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  }

  function safeUrl(value) {
    var text = String(value || "").trim();
    if (text.indexOf("//") === 0) { text = "https:" + text; }
    if (/^https?:\/\//i.test(text)) { return text; }
    return "";
  }

  function platformLabel(platform) {
    return PLATFORM_LABELS[platform] || (platform ? platform : "未知");
  }
  function kindLabel(kind) { return KIND_LABELS[kind] || kind || "内容"; }
  function statusInfo(status) {
    return STATUS_META[status] || [status || "未知", "pill-muted"];
  }
  function statusPill(status) {
    var info = statusInfo(status);
    return '<span class="pill ' + info[1] + '">' + escapeHtml(info[0]) + "</span>";
  }

  function formatSize(bytes) {
    var n = Number(bytes) || 0;
    if (n < 1024) { return n + " B"; }
    if (n < 1024 * 1024) { return (n / 1024).toFixed(1) + " KB"; }
    return (n / 1024 / 1024).toFixed(2) + " MB";
  }

  function formatDuration(ms) {
    var seconds = Math.round((Number(ms) || 0) / 1000);
    if (seconds <= 0) { return ""; }
    var m = Math.floor(seconds / 60);
    var s = seconds % 60;
    return m > 0 ? m + " 分 " + s + " 秒" : s + " 秒";
  }

  function toast(message, kind) {
    var el = $("toast");
    if (!el) { return; }
    el.textContent = message;
    el.className = "toast" + (kind ? " toast-" + kind : "");
    el.classList.remove("hidden");
    if (state.toastTimer) { window.clearTimeout(state.toastTimer); }
    state.toastTimer = window.setTimeout(function () { el.classList.add("hidden"); }, 3600);
  }

  function setConnection(text, kind) {
    var el = $("connectionBadge");
    if (!el) { return; }
    el.textContent = text;
    el.className = "pill " + (kind || "pill-muted");
  }

  function ApiError(message, status, code) {
    this.name = "ApiError";
    this.message = message;
    this.status = status || 0;
    this.code = code || "error";
  }
  ApiError.prototype = Object.create(Error.prototype);

  async function api(path, options) {
    options = options || {};
    var headers = { "Accept": "application/json" };
    if (options.body !== undefined) { headers["Content-Type"] = "application/json"; }
    var token = options.token !== undefined ? options.token : state.token;
    if (token) { headers["Authorization"] = "Bearer " + token; }
    var response;
    try {
      response = await window.fetch(path, {
        method: options.method || "GET",
        headers: headers,
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
        cache: "no-store",
      });
    } catch (networkError) {
      throw new ApiError("无法连接后端服务，请确认 server/app.py 正在运行", 0, "network_error");
    }
    var text = await response.text();
    var data = null;
    try { data = text ? JSON.parse(text) : {}; } catch (parseError) { data = null; }
    if (!response.ok) {
      var message = (data && data.message) || ("请求失败（HTTP " + response.status + "）");
      throw new ApiError(message, response.status, (data && data.error) || "http_error");
    }
    return data || {};
  }

  // ------------------------------------------------------------------
  // Session & settings
  // ------------------------------------------------------------------
  async function checkHealth() {
    try {
      var health = await api("/api/health", { token: "" });
      setConnection("服务在线 · v" + health.version, "pill-teal");
      return true;
    } catch (error) {
      setConnection("后端未连接", "pill-danger");
      return false;
    }
  }

  function saveSession(token, user) {
    state.token = token || "";
    state.user = user || null;
    safeStorageSet("omni_token", state.token);
    renderAuth();
  }

  function renderAuth() {
    var label = $("authLabel");
    var openBtn = $("authOpenBtn");
    var guestBtn = $("guestBtn");
    if (!state.user) {
      label.textContent = "未登录";
      openBtn.textContent = "登录 / 注册";
      guestBtn.hidden = true;
      return;
    }
    label.textContent = state.user.guest
      ? "访客模式 · " + (state.user.username || "访客")
      : "账号 · " + (state.user.display_name || state.user.username);
    openBtn.textContent = state.user.guest ? "登录 / 注册" : "切换账号";
    guestBtn.hidden = !!state.user.guest;
  }

  async function startGuest() {
    var data = await api("/api/auth/guest", { method: "POST", body: {}, token: "" });
    saveSession(data.token, data.user);
    return data;
  }

  async function ensureSession() {
    if (state.token) {
      try {
        var me = await api("/api/auth/me");
        state.user = me.user;
        renderAuth();
        return;
      } catch (error) {
        if (error.status === 401 || error.status === 404) {
          saveSession("", null);
        }
      }
    }
    await startGuest();
  }

  function fillSelect(select, value, allowed) {
    var numeric = parseInt(value, 10);
    if (allowed.indexOf(numeric) < 0) { numeric = allowed[0]; }
    select.value = String(numeric);
  }

  async function loadSettings() {
    try {
      var data = await api("/api/settings");
      if (data && data.settings) {
        state.settings = data.settings;
        applySettingsToForms(state.settings);
      }
    } catch (error) {
      if (error.status !== 401) { toast(error.message, "error"); }
    }
  }

  function applySettingsToForms(settings) {
    fillSelect($("setConcurrency"), settings.concurrency, [1, 2, 3, 4, 6]);
    fillSelect($("setAccountPages"), settings.account_max_pages, [1, 2, 3, 5, 10]);
    $("setImages").checked = !!settings.download_images;
    $("setVideo").checked = !!settings.download_video;
    $("setAudio").checked = !!settings.download_audio;
    fillSelect($("optConcurrency"), settings.concurrency, [1, 2, 3, 4, 6]);
    fillSelect($("optAccountPages"), settings.account_max_pages, [1, 2, 3, 5, 10]);
    $("optImages").checked = !!settings.download_images;
    $("optVideo").checked = !!settings.download_video;
    $("optAudio").checked = !!settings.download_audio;
    updateOptionsSummary();
  }

  async function saveSettings(event) {
    if (event) { event.preventDefault(); }
    var button = $("saveSettingsBtn");
    var payload = {
      concurrency: parseInt($("setConcurrency").value, 10) || 2,
      account_max_pages: parseInt($("setAccountPages").value, 10) || 3,
      download_images: $("setImages").checked,
      download_video: $("setVideo").checked,
      download_audio: $("setAudio").checked,
    };
    button.disabled = true;
    button.textContent = "保存中…";
    try {
      var data = await api("/api/settings", { method: "PUT", body: payload });
      state.settings = data.settings || payload;
      $("settingsStatus").textContent = "已保存，后续新任务将使用这些默认设置。";
      toast("设置已保存", "success");
    } catch (error) {
      $("settingsStatus").textContent = error.message;
      toast(error.message, "error");
    } finally {
      button.disabled = false;
      button.textContent = "保存设置";
    }
  }

  function updateOptionsSummary() {
    var parts = [];
    if ($("optImages").checked) { parts.push("图片"); }
    if ($("optVideo").checked) { parts.push("视频"); }
    if ($("optAudio").checked) { parts.push("原声"); }
    if (!parts.length) { parts.push("仅元数据"); }
    $("optionsSummary").textContent = parts.join(" / ") +
      " · 并发 " + $("optConcurrency").value +
      " · 账号 " + $("optAccountPages").value + " 页";
  }

  function readComposerOptions() {
    return {
      download_images: $("optImages").checked,
      download_video: $("optVideo").checked,
      download_audio: $("optAudio").checked,
      concurrency: parseInt($("optConcurrency").value, 10) || 2,
      account_max_pages: parseInt($("optAccountPages").value, 10) || 3,
    };
  }

  // ------------------------------------------------------------------
  // Preview
  // ------------------------------------------------------------------
  function previewLoading() {
    var panel = $("previewPanel");
    panel.classList.remove("hidden");
    panel.innerHTML = '<div class="preview-loading"><span class="spinner"></span><span>正在解析内容信息…</span></div>';
  }

  function attachBrokenImageHandlers(root) {
    var images = root.querySelectorAll("img");
    for (var i = 0; i < images.length; i++) {
      images[i].addEventListener("error", function () { this.classList.add("img-broken"); });
    }
  }

  async function runPreview() {
    var raw = $("urlsInput").value.trim();
    if (!raw) { toast("请先粘贴至少一个链接或分享口令", "error"); return; }
    var button = $("previewBtn");
    button.disabled = true;
    previewLoading();
    try {
      var data = await api("/api/parse", { method: "POST", body: { url: raw } });
      if (data.account) {
        state.preview = { account: true, platform: data.platform, message: data.message };
        $("previewPanel").innerHTML =
          '<div class="preview-account"><strong>' + escapeHtml(platformLabel(data.platform)) +
          '账号主页</strong><p class="hint">' + escapeHtml(data.message) + "</p></div>";
      } else if (data.item) {
        var item = data.item;
        var selected = [];
        var count = (item.image_candidates || []).length;
        for (var i = 0; i < count; i++) { selected.push(i); }
        state.preview = { account: false, item: item, selected: selected };
        renderPreviewItem();
      } else {
        $("previewPanel").innerHTML = '<div class="preview-account">解析完成，但未返回内容信息。</div>';
      }
    } catch (error) {
      state.preview = null;
      $("previewPanel").innerHTML = '<div class="task-error">解析失败：' + escapeHtml(error.message) + "</div>";
    } finally {
      button.disabled = false;
    }
  }

  function renderPreviewItem() {
    var panel = $("previewPanel");
    if (!state.preview || !state.preview.item) {
      panel.classList.add("hidden");
      panel.innerHTML = "";
      return;
    }
    var item = state.preview.item;
    var cover = safeUrl(item.cover_url);
    var source = safeUrl(item.source_url);
    var facts = [];
    var duration = formatDuration(item.duration_ms);
    if (duration) { facts.push("时长 " + duration); }
    if (item.author) { facts.push("作者 " + item.author); }
    if ((item.image_candidates || []).length) { facts.push("图片 " + item.image_candidates.length + " 张"); }
    if ((item.video_urls || []).length) { facts.push("视频候选 " + item.video_urls.length + " 个"); }
    if ((item.audio_urls || []).length) { facts.push("原声候选 " + item.audio_urls.length + " 个"); }
    if (item.stats && item.stats.view) { facts.push("播放 " + item.stats.view); }
    if (item.stats && item.stats.like) { facts.push("点赞 " + item.stats.like); }

    var parts = [];
    parts.push('<div class="preview-item-head">');
    parts.push('<div class="preview-cover">' +
      (cover ? '<img src="' + escapeHtml(cover) + '" alt="" referrerpolicy="no-referrer" loading="lazy">' +
        '<span>' + escapeHtml(kindLabel(item.kind)) + "</span>" : escapeHtml(kindLabel(item.kind))) +
      "</div>");
    parts.push('<div class="preview-meta"><div class="preview-badges">' +
      '<span class="pill pill-accent">' + escapeHtml(platformLabel(item.platform)) + "</span>" +
      '<span class="pill pill-teal">' + escapeHtml(kindLabel(item.kind)) + "</span>" +
      (item.music_title ? '<span class="pill pill-muted">含音乐原声</span>' : "") +
      "</div>");
    parts.push('<div class="preview-title">' + escapeHtml(item.title || "未命名内容") + "</div>");
    parts.push('<div class="preview-author">' + escapeHtml(item.author || "未知作者") + "</div>");
    parts.push('<div class="preview-facts">');
    for (var f = 0; f < facts.length; f++) { parts.push("<span>" + escapeHtml(facts[f]) + "</span>"); }
    parts.push("</div>");
    if (item.music_title || item.music_author) {
      parts.push('<div class="preview-note">音乐原声：' +
        escapeHtml(item.music_title || "未知原声") +
        (item.music_author ? " · " + escapeHtml(item.music_author) : "") + "</div>");
    }
    if (source) {
      parts.push('<div class="preview-note">来源：<a href="' + escapeHtml(source) +
        '" target="_blank" rel="noopener noreferrer">' + escapeHtml(source) + "</a></div>");
    }
    parts.push("</div></div>");

    var candidates = item.image_candidates || [];
    if (item.kind === "note" && candidates.length > 0) {
      parts.push('<div class="image-picker"><div class="image-picker-head"><span id="pickerCount"></span>' +
        '<div class="image-picker-actions">' +
        (candidates.length > 1 ? '<button class="btn btn-small btn-ghost" type="button" data-picker="all">全选</button>' +
          '<button class="btn btn-small btn-ghost" type="button" data-picker="clear">清空</button>' : "") +
        "</div></div><div class=\"image-grid\">");
      for (var i = 0; i < candidates.length; i++) {
        var urls = candidates[i] || [];
        var src = safeUrl(urls[0] || "");
        var selected = state.preview.selected.indexOf(i) >= 0;
        parts.push('<label class="image-tile' + (selected ? " selected" : "") + '" data-tile="' + i + '">' +
          '<input type="checkbox" data-image-index="' + i + '"' + (selected ? " checked" : "") + ">" +
          '<span class="image-tile-frame">' +
          (src ? '<img src="' + escapeHtml(src) + '" alt="" referrerpolicy="no-referrer" loading="lazy">' : "") +
          '<span>图 ' + (i + 1) + '</span></span><span class="image-tile-index">' + (i + 1) + "</span></label>");
      }
      parts.push("</div></div>");
    }
    panel.classList.remove("hidden");
    panel.innerHTML = parts.join("");
    attachBrokenImageHandlers(panel);
    bindPreviewInteractions();
    updatePickerCount();
  }

  function bindPreviewInteractions() {
    var panel = $("previewPanel");
    var checkboxes = panel.querySelectorAll("input[data-image-index]");
    for (var i = 0; i < checkboxes.length; i++) {
      checkboxes[i].addEventListener("change", function () {
        var index = parseInt(this.getAttribute("data-image-index"), 10);
        if (!state.preview || !state.preview.item) { return; }
        var position = state.preview.selected.indexOf(index);
        if (this.checked && position < 0) { state.preview.selected.push(index); }
        if (!this.checked && position >= 0) { state.preview.selected.splice(position, 1); }
        var tile = this.closest(".image-tile");
        if (tile) { tile.classList.toggle("selected", this.checked); }
        updatePickerCount();
      });
    }
    var allBtn = panel.querySelector('[data-picker="all"]');
    if (allBtn) {
      allBtn.addEventListener("click", function () {
        if (!state.preview || !state.preview.item) { return; }
        state.preview.selected = [];
        for (var i = 0; i < (state.preview.item.image_candidates || []).length; i++) {
          state.preview.selected.push(i);
        }
        renderPreviewItem();
      });
    }
    var clearBtn = panel.querySelector('[data-picker="clear"]');
    if (clearBtn) {
      clearBtn.addEventListener("click", function () {
        if (!state.preview || !state.preview.item) { return; }
        state.preview.selected = [];
        renderPreviewItem();
      });
    }
  }

  function updatePickerCount() {
    var el = $("pickerCount");
    if (!el || !state.preview || !state.preview.item) { return; }
    var total = (state.preview.item.image_candidates || []).length;
    el.textContent = "已选 " + state.preview.selected.length + " / " + total + " 张（按原序号保存）";
  }

  // ------------------------------------------------------------------
  // Tasks
  // ------------------------------------------------------------------
  async function createTask() {
    var lines = $("urlsInput").value.split(/\r?\n/).map(function (s) { return s.trim(); })
      .filter(function (s) { return s.length > 0; });
    if (!lines.length) { toast("请先粘贴至少一个链接", "error"); return; }
    var options = readComposerOptions();
    if (lines.length === 1 && state.preview && !state.preview.account &&
        state.preview.item && state.preview.item.kind === "note" &&
        (state.preview.item.image_candidates || []).length > 1) {
      if (!state.preview.selected.length) { toast("请至少选择一张要下载的图片", "error"); return; }
      if (state.preview.selected.length < state.preview.item.image_candidates.length) {
        options.selected_images = state.preview.selected.slice().sort(function (a, b) { return a - b; });
      }
    }
    var button = $("createTaskBtn");
    button.disabled = true;
    button.textContent = "创建中…";
    try {
      var data = await api("/api/tasks", { method: "POST", body: { urls: lines, options: options } });
      toast(data.duplicate ? "检测到重复任务，已关联到队列中的任务" : "任务已创建，正在处理",
        "success");
      await refreshTasks(false);
      if (data.task && data.task.id) { await selectTask(data.task.id); }
      var detail = $("taskDetail");
      if (detail && detail.scrollIntoView) {
        detail.scrollIntoView({ behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth", block: "nearest" });
      }
    } catch (error) {
      toast(error.message, "error");
    } finally {
      button.disabled = false;
      button.textContent = "创建提取任务";
    }
  }

  async function refreshTasks(showError) {
    try {
      var data = await api("/api/tasks");
      state.tasks = data.tasks || [];
      renderTaskList();
      setConnection("服务在线 · v6.0", "pill-teal");
      if (state.selectedId && state.detail && !state.tasks.some(function (t) { return t.id === state.selectedId; })) {
        state.selectedId = null;
        state.detail = null;
        renderDetail();
      }
    } catch (error) {
      if (error.status === 0) { setConnection("后端未连接", "pill-danger"); }
      if (showError) { toast(error.message, "error"); }
    }
  }

  async function selectTask(taskId) {
    state.selectedId = taskId;
    renderTaskList();
    await loadDetail(taskId, true);
  }

  async function loadDetail(taskId, silent) {
    try {
      var data = await api("/api/tasks/" + encodeURIComponent(taskId));
      if (state.selectedId === taskId) {
        state.detail = data.task;
        renderDetail();
      }
    } catch (error) {
      if (!silent) { toast(error.message, "error"); }
      if (error.status === 404 && state.selectedId === taskId) {
        state.selectedId = null;
        state.detail = null;
        renderDetail();
      }
    }
  }

  async function doTaskAction(taskId, action) {
    try {
      var data = await api("/api/tasks/" + encodeURIComponent(taskId) + "/" + action, {
        method: "POST", body: {},
      });
      toast("操作成功：" + statusInfo(data.task && data.task.status)[0], "success");
      await refreshTasks(false);
      if (state.selectedId === taskId) {
        state.detail = data.task;
        renderDetail();
      }
    } catch (error) {
      toast(error.message, "error");
    }
  }

  function taskActionsHtml(task) {
    var status = task.status;
    var buttons = [];
    function add(action, label, cls) {
      buttons.push('<button class="btn btn-small ' + (cls || "btn-ghost") + '" type="button" data-task-action="' +
        action + '" data-task-id="' + escapeHtml(task.id) + '">' + escapeHtml(label) + "</button>");
    }
    if (status === "queued" || status === "running") {
      add("pause", "暂停");
      add("cancel", "取消任务", "btn-danger-ghost");
    } else if (status === "paused") {
      add("resume", "继续", "btn-teal");
      add("cancel", "取消任务", "btn-danger-ghost");
    } else if (status === "failed" || status === "cancelled") {
      add("retry", "重试", "btn-primary");
    }
    return buttons.join("");
  }

  function taskSummaryTitle(task) {
    var urls = task.urls || [];
    if (!urls.length) { return "任务 #" + task.id; }
    return urls[0];
  }

  function renderTaskList() {
    var list = $("taskList");
    var empty = $("taskEmpty");
    var count = $("taskCount");
    if (!list || !empty || !count) { return; }
    count.textContent = String(state.tasks.length);
    if (!state.tasks.length) {
      list.innerHTML = "";
      empty.classList.remove("hidden");
      return;
    }
    empty.classList.add("hidden");
    var html = [];
    state.tasks.forEach(function (task) {
      var selected = task.id === state.selectedId;
      var progress = Math.max(0, Math.min(100, Math.round((Number(task.progress) || 0) * 100)));
      var urls = task.urls || [];
      var more = urls.length > 1 ? " 等 " + urls.length + " 个链接" : "";
      html.push('<article class="task-card' + (selected ? " selected" : "") +
        '" data-task-card="' + escapeHtml(task.id) + '" tabindex="0" role="button" aria-label="查看任务 ' + escapeHtml(task.id) + '">');
      html.push('<div class="task-top"><div class="task-title">#' + escapeHtml(task.id) + " · " +
        escapeHtml(taskSummaryTitle(task)) + "</div>" + statusPill(task.status) + "</div>");
      html.push('<div class="task-sub">' + escapeHtml((task.items ? task.items.length + " 个作品 · " : "") +
        "并发 " + ((task.options && task.options.concurrency) || "?") + more) + "</div>");
      html.push('<progress class="progress ' + (task.status === "paused" ? "is-paused" :
        task.status === "failed" ? "is-failed" : task.status === "completed" ? "is-completed" : "") +
        '" max="100" value="' + progress + '"></progress>');
      if (task.message) {
        html.push('<div class="task-message">' + escapeHtml(task.message) + " · " + progress + "%</div>");
      }
      if (task.error) {
        html.push('<div class="task-error">' + escapeHtml(task.error) + "</div>");
      }
      var actions = taskActionsHtml(task);
      if (actions) { html.push('<div class="task-actions">' + actions + "</div>"); }
      html.push("</article>");
    });
    list.innerHTML = html.join("");
  }

  function bindTaskListEvents() {
    var list = $("taskList");
    if (!list) { return; }
    list.addEventListener("click", function (event) {
      var actionBtn = event.target.closest("[data-task-action]");
      if (actionBtn) {
        event.stopPropagation();
        doTaskAction(actionBtn.getAttribute("data-task-id"), actionBtn.getAttribute("data-task-action"));
        return;
      }
      var card = event.target.closest("[data-task-card]");
      if (card) { selectTask(card.getAttribute("data-task-card")); }
    });
    list.addEventListener("keydown", function (event) {
      if (event.key !== "Enter" && event.key !== " ") { return; }
      var card = event.target.closest("[data-task-card]");
      if (card) { event.preventDefault(); selectTask(card.getAttribute("data-task-card")); }
    });
  }

  // ------------------------------------------------------------------
  // Task detail
  // ------------------------------------------------------------------
  function detailEmptyHtml() {
    return '<div class="empty-state empty-small"><strong>选择左侧任务查看详情</strong>' +
      "<p>详情包含每个作品的文件、失败原因与处理日志。</p></div>";
  }

  function renderDetail() {
    var badge = $("detailBadge");
    var body = $("detailBody");
    if (!body || !badge) { return; }
    var task = state.detail;
    if (!task || task.id !== state.selectedId) {
      badge.textContent = "未选择";
      badge.className = "pill pill-muted";
      body.innerHTML = detailEmptyHtml();
      return;
    }
    badge.textContent = statusInfo(task.status)[0];
    badge.className = "pill " + statusInfo(task.status)[1];
    var progress = Math.max(0, Math.min(100, Math.round((Number(task.progress) || 0) * 100)));
    var parts = [];
    parts.push('<div class="task-title">#' + escapeHtml(task.id) + "</div>");
    var urls = task.urls || [];
    parts.push('<div class="detail-urls">' + urls.map(function (u) {
      var safe = safeUrl(u);
      return safe ? '<div><a href="' + escapeHtml(safe) + '" target="_blank" rel="noopener noreferrer">' +
        escapeHtml(u) + "</a></div>" : "<div>" + escapeHtml(u) + "</div>";
    }).join("") + "</div>");
    parts.push('<progress class="progress ' + (task.status === "paused" ? "is-paused" :
      task.status === "failed" ? "is-failed" : task.status === "completed" ? "is-completed" : "") +
      '" max="100" value="' + progress + '"></progress>');
    parts.push('<div class="task-message">' + escapeHtml(task.message || "等待处理") + " · " + progress + "%</div>");
    if (task.error) { parts.push('<div class="task-error">' + escapeHtml(task.error) + "</div>"); }
    var actions = taskActionsHtml(task);
    if (actions) { parts.push('<div class="detail-actions">' + actions + "</div>"); }

    var items = task.items || [];
    if (!items.length) {
      parts.push('<div class="empty-state empty-small">' + (task.status === "failed" ?
        "<strong>任务失败</strong><p>查看上方错误信息与处理日志。</p>" :
        "<strong>尚未解析出作品</strong><p>任务运行后这里会显示图文、视频或原声文件。</p>") + "</div>");
    }
    items.forEach(function (item, index) {
      parts.push('<div class="item-card">');
      parts.push('<div class="item-head"><div><div class="preview-badges">' +
        '<span class="pill pill-accent">' + escapeHtml(platformLabel(item.platform)) + "</span>" +
        '<span class="pill pill-teal">' + escapeHtml(kindLabel(item.kind)) + "</span>" +
        "</div>");
      parts.push('<div class="item-title">' + (index + 1) + ". " +
        escapeHtml(item.title || item.source_url || "内容 " + item.item_id) + "</div>");
      parts.push('<div class="item-meta">' + escapeHtml(item.author || "") +
        (item.item_id ? " · ID " + escapeHtml(item.item_id) : "") +
        (item.error ? " · 失败原因：" + escapeHtml(item.error) : "") + "</div></div>");
      parts.push(statusPill(item.status));
      parts.push("</div>");
      var files = item.files || [];
      if (files.length) {
        parts.push('<div class="file-list">');
        files.forEach(function (file, fileIndex) {
          parts.push('<div class="file-row"><div><span class="file-name">' + escapeHtml(file.name) +
            '</span> <span class="file-meta">' + escapeHtml(formatSize(file.size)) +
            (file.done ? "" : " · " + escapeHtml(file.error || "等待下载")) + "</span></div>");
          if (file.done) {
            parts.push('<button class="btn btn-small btn-ghost" type="button" data-download="' +
              escapeHtml(file.name) + '" data-download-task="' + escapeHtml(task.id) +
              '" data-download-item="' + index + '">下载</button>');
          }
          parts.push("</div>");
        });
        parts.push("</div>");
      } else if (item.status === "failed" && item.error) {
        parts.push('<div class="task-error">' + escapeHtml(item.error) + "</div>");
      }
      parts.push("</div>");
    });
    var logs = task.logs || [];
    parts.push('<details class="logs-box"><summary>处理日志（' + logs.length +
      ' 行）</summary><pre>' + escapeHtml(logs.join("\n") || "暂无日志") + "</pre></details>");
    body.innerHTML = parts.join("");
  }

  async function downloadFile(button) {
    var taskId = button.getAttribute("data-download-task");
    var itemIndex = button.getAttribute("data-download-item");
    var fileName = button.getAttribute("data-download");
    var original = button.textContent;
    button.disabled = true;
    button.textContent = "下载中…";
    try {
      var url = "/api/tasks/" + encodeURIComponent(taskId) + "/items/" + itemIndex +
        "/files/" + encodeURIComponent(fileName);
      var response = await window.fetch(url, {
        headers: { "Authorization": "Bearer " + state.token },
      });
      if (!response.ok) {
        var message = "下载失败（HTTP " + response.status + "）";
        try { var data = await response.json(); if (data && data.message) { message = data.message; } } catch (e) { /* ignore */ }
        throw new Error(message);
      }
      var blob = await response.blob();
      var objectUrl = URL.createObjectURL(blob);
      var link = document.createElement("a");
      link.href = objectUrl;
      link.download = fileName;
      link.rel = "noopener";
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.setTimeout(function () { URL.revokeObjectURL(objectUrl); }, 10000);
      toast("已开始下载 " + fileName + "（微信内置浏览器若无法保存，请用系统浏览器打开）", "success");
    } catch (error) {
      toast(error.message || "下载失败", "error");
    } finally {
      button.disabled = false;
      button.textContent = original;
    }
  }

  function bindDetailEvents() {
    var body = $("detailBody");
    if (!body) { return; }
    body.addEventListener("click", function (event) {
      var downloadBtn = event.target.closest("[data-download]");
      if (downloadBtn) {
        downloadFile(downloadBtn);
        return;
      }
      var actionBtn = event.target.closest("[data-task-action]");
      if (actionBtn) {
        doTaskAction(actionBtn.getAttribute("data-task-id"), actionBtn.getAttribute("data-task-action"));
      }
    });
  }

  // ------------------------------------------------------------------
  // Auth modal
  // ------------------------------------------------------------------
  function openAuthModal() {
    $("authModal").classList.remove("hidden");
    $("authError").classList.add("hidden");
    $("authUsername").focus();
  }
  function closeAuthModal() { $("authModal").classList.add("hidden"); }
  function setAuthMode(mode) {
    state.authMode = mode === "register" ? "register" : "login";
    $("loginTab").classList.toggle("active", state.authMode === "login");
    $("registerTab").classList.toggle("active", state.authMode === "register");
    $("authModalTitle").textContent = state.authMode === "register" ? "注册账号" : "账号登录";
    $("authSubmitBtn").textContent = state.authMode === "register" ? "注册并登录" : "登录";
    $("authError").classList.add("hidden");
  }
  async function submitAuth(event) {
    event.preventDefault();
    var username = $("authUsername").value.trim();
    var password = $("authPassword").value;
    var errorEl = $("authError");
    var button = $("authSubmitBtn");
    errorEl.classList.add("hidden");
    button.disabled = true;
    try {
      var endpoint = state.authMode === "register" ? "/api/auth/register" : "/api/auth/login";
      var data = await api(endpoint, { method: "POST", body: { username: username, password: password }, token: "" });
      saveSession(data.token, data.user);
      closeAuthModal();
      $("authForm").reset();
      toast((state.authMode === "register" ? "注册成功：" : "欢迎回来，") +
        (data.user.display_name || data.user.username), "success");
      await loadSettings();
      await refreshTasks(false);
      if (state.selectedId) { await loadDetail(state.selectedId, true); }
    } catch (error) {
      errorEl.textContent = error.message;
      errorEl.classList.remove("hidden");
    } finally {
      button.disabled = false;
    }
  }
  async function switchGuest() {
    try {
      await startGuest();
      closeAuthModal();
      toast("已切换到新的访客会话", "success");
      await loadSettings();
      await refreshTasks(false);
      if (state.selectedId) { await loadDetail(state.selectedId, true); }
    } catch (error) {
      toast(error.message, "error");
    }
  }
  async function wechatLogin() {
    var errorEl = $("authError");
    errorEl.classList.add("hidden");
    var params = new URLSearchParams(window.location.search);
    var code = params.get("code") || "";
    try {
      var data = await api("/api/auth/wechat", {
        method: "POST", body: { mode: "miniprogram", code: code || "demo-code" }, token: "",
      });
      saveSession(data.token, data.user);
      closeAuthModal();
      toast("微信授权登录成功", "success");
      await loadSettings();
      await refreshTasks(false);
    } catch (error) {
      errorEl.textContent = error.message;
      errorEl.classList.remove("hidden");
    }
  }

  // ------------------------------------------------------------------
  // Polling & boot
  // ------------------------------------------------------------------
  async function pollTick() {
    if (state.polling || document.hidden) { return; }
    state.polling = true;
    try {
      var data = await api("/api/tasks");
      state.tasks = data.tasks || [];
      renderTaskList();
      if (state.selectedId) {
        try {
          var detail = await api("/api/tasks/" + encodeURIComponent(state.selectedId));
          state.detail = detail.task;
          renderDetail();
        } catch (error) {
          if (error.status === 404) {
            state.selectedId = null;
            state.detail = null;
            renderDetail();
          }
        }
      }
      setConnection("服务在线 · v6.0", "pill-teal");
    } catch (error) {
      if (error.status === 0) { setConnection("后端未连接", "pill-danger"); }
    } finally {
      state.polling = false;
    }
  }

  function bindEvents() {
    $("previewBtn").addEventListener("click", runPreview);
    $("createTaskBtn").addEventListener("click", createTask);
    $("refreshTasksBtn").addEventListener("click", function () { refreshTasks(true); if (state.selectedId) { loadDetail(state.selectedId, true); } });
    $("settingsForm").addEventListener("submit", saveSettings);
    ["optImages", "optVideo", "optAudio", "optConcurrency", "optAccountPages"].forEach(function (id) {
      $(id).addEventListener("change", updateOptionsSummary);
    });
    $("authOpenBtn").addEventListener("click", openAuthModal);
    $("guestBtn").addEventListener("click", switchGuest);
    $("authCloseBtn").addEventListener("click", closeAuthModal);
    $("authBackdrop").addEventListener("click", closeAuthModal);
    $("modalGuestBtn").addEventListener("click", switchGuest);
    $("wechatLoginBtn").addEventListener("click", wechatLogin);
    $("loginTab").addEventListener("click", function () { setAuthMode("login"); });
    $("registerTab").addEventListener("click", function () { setAuthMode("register"); });
    $("authForm").addEventListener("submit", submitAuth);
    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape") { closeAuthModal(); }
    });
    bindTaskListEvents();
    bindDetailEvents();
  }

  async function boot() {
    $("apiBaseLabel").textContent = "API: " + window.location.origin;
    var params = new URLSearchParams(window.location.search);
    var fromWechat = params.get("from") === "wechat";
    if (fromWechat) { $("wechatBanner").classList.remove("hidden"); }
    bindEvents();
    setAuthMode("login");
    updateOptionsSummary();

    var online = await checkHealth();
    if (!online) {
      $("authLabel").textContent = "后端未连接";
      toast("无法连接后端服务，请先运行 python3 server/app.py", "error");
      return;
    }

    if (fromWechat && params.get("code")) {
      try {
        var wx = await api("/api/auth/wechat", {
          method: "POST", body: { mode: "mp", code: params.get("code") }, token: "",
        });
        saveSession(wx.token, wx.user);
        toast("微信授权登录成功", "success");
      } catch (error) {
        toast("微信授权不可用：" + error.message + "，已回退访客模式", "error");
      }
    }

    try {
      await ensureSession();
      await loadSettings();
      await refreshTasks(false);
    } catch (error) {
      $("authLabel").textContent = "会话创建失败";
      toast(error.message, "error");
    }
    window.setInterval(pollTick, 1600);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot);
  } else {
    boot();
  }
})();
