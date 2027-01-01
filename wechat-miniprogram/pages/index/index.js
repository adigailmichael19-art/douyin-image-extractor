// OmniMedia 6.0 最小小程序参考实现：复用后端 API；需在微信公众平台完成域名、类目与隐私配置。
const STATUS_TEXT = {
  queued: "排队中", running: "处理中", paused: "已暂停",
  completed: "已完成", failed: "失败", cancelled: "已取消"
};

Page({
  data: {
    links: "",
    optImages: true, optVideo: true, optAudio: true,
    busy: false, error: "", preview: null,
    tasks: [], detail: null,
    apiBase: getApp().globalData.apiBase,
    statusText: STATUS_TEXT
  },

  onLoad() {
    this.ensureSession().then(() => this.refresh()).catch((err) => this.showError(err));
    this.timer = setInterval(() => {
      if (!this.data.busy) { this.refresh(); }
    }, 2500);
  },
  onUnload() { if (this.timer) { clearInterval(this.timer); } },

  apiBase() {
    return (getApp().globalData.apiBase || "").replace(/\/+$/, "");
  },
  token() { return getApp().globalData.token || ""; },
  showError(err) {
    const message = (err && (err.message || err.errMsg)) || "请求失败";
    this.setData({ error: String(message) });
  },
  request(path, options) {
    options = options || {};
    return new Promise((resolve, reject) => {
      wx.request({
        url: this.apiBase() + path,
        method: options.method || "GET",
        data: options.data || {},
        header: Object.assign({ "Content-Type": "application/json" },
          this.token() ? { "Authorization": "Bearer " + this.token() } : {}),
        success: (res) => {
          if (res.statusCode >= 200 && res.statusCode < 300) { resolve(res.data || {}); }
          else { reject(new Error((res.data && res.data.message) || ("HTTP " + res.statusCode))); }
        },
        fail: reject
      });
    });
  },
  ensureSession() {
    return new Promise((resolve) => {
      wx.login({
        success: (loginRes) => {
          if (!loginRes.code) { resolve(); return; }
          this.request("/api/auth/wechat", { method: "POST", data: { mode: "miniprogram", code: loginRes.code } })
            .then((data) => { getApp().globalData.token = data.token; getApp().globalData.user = data.user; resolve(); })
            .catch(() => {
              // 未配置 WECHAT_APPID/SECRET 时后端返回 503；不伪造授权，回退访客会话。
              this.request("/api/auth/guest", { method: "POST", data: {} })
                .then((data) => { getApp().globalData.token = data.token; getApp().globalData.user = data.user; resolve(); })
                .catch(() => resolve());
            });
        },
        fail: () => resolve()
      });
    });
  },

  onLinksInput(e) { this.setData({ links: e.detail.value, error: "" }); },
  toggleImages() { this.setData({ optImages: !this.data.optImages }); },
  toggleVideo() { this.setData({ optVideo: !this.data.optVideo }); },
  toggleAudio() { this.setData({ optAudio: !this.data.optAudio }); },

  preview() {
    if (!this.data.links.trim()) { this.showError("请先粘贴链接"); return; }
    this.setData({ busy: true, error: "", preview: null });
    this.request("/api/parse", { method: "POST", data: { url: this.data.links.trim() } })
      .then((data) => {
        if (data.account) {
          this.setData({ preview: { title: "账号主页（请创建批量任务）", meta: data.message || "" } });
        } else if (data.item) {
          const it = data.item;
          this.setData({ preview: {
            title: it.title || "未命名内容",
            meta: [it.platform, it.kind, it.author, it.music_title].filter(Boolean).join(" · ")
          }});
        }
      })
      .catch((err) => this.showError(err))
      .finally(() => this.setData({ busy: false }));
  },
  createTask() {
    const lines = this.data.links.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    if (!lines.length) { this.showError("请先粘贴链接"); return; }
    this.setData({ busy: true, error: "" });
    this.request("/api/tasks", {
      method: "POST",
      data: { urls: lines, options: {
        download_images: this.data.optImages,
        download_video: this.data.optVideo,
        download_audio: this.data.optAudio,
        concurrency: 2, account_max_pages: 3
      }}
    }).then(() => this.refresh())
      .catch((err) => this.showError(err))
      .finally(() => this.setData({ busy: false }));
  },
  refresh() {
    return this.request("/api/tasks").then((data) => {
      const tasks = (data.tasks || []).map((t) => Object.assign({}, t, {
        percent: Math.round((Number(t.progress) || 0) * 100)
      }));
      this.setData({ tasks });
      if (this.data.detail) { this.loadDetailById(this.data.detail.id); }
    }).catch(() => {});
  },
  taskAction(e) {
    const id = e.currentTarget.dataset.id;
    const action = e.currentTarget.dataset.action;
    this.request("/api/tasks/" + id + "/" + action, { method: "POST", data: {} })
      .then(() => this.refresh())
      .catch((err) => this.showError(err));
  },
  loadDetail(e) { this.loadDetailById(e.currentTarget.dataset.id); },
  loadDetailById(id) {
    this.request("/api/tasks/" + id)
      .then((data) => this.setData({ detail: data.task }))
      .catch((err) => this.showError(err));
  },
  saveFile(e) {
    const ds = e.currentTarget.dataset;
    const file = ds.file || "";
    const url = this.apiBase() + "/api/tasks/" + ds.task + "/items/" + ds.item + "/files/" + encodeURIComponent(file);
    wx.showLoading({ title: "下载中…" });
    wx.downloadFile({
      url,
      header: this.token() ? { "Authorization": "Bearer " + this.token() } : {},
      success: (res) => {
        if (res.statusCode !== 200) { this.showError("下载失败 HTTP " + res.statusCode); return; }
        const ext = file.toLowerCase();
        if (/\.(jpg|jpeg|png|webp)$/.test(ext)) {
          wx.saveImageToPhotosAlbum({
            filePath: res.tempFilePath,
            success: () => wx.showToast({ title: "已保存到相册" }),
            fail: (err) => this.showError(err)
          });
        } else if (/\.mp4$/.test(ext)) {
          wx.saveVideoToPhotosAlbum({
            filePath: res.tempFilePath,
            success: () => wx.showToast({ title: "已保存到相册" }),
            fail: (err) => this.showError(err)
          });
        } else {
          wx.showToast({ title: "小程序内仅支持保存图片/视频到相册，其他文件请用网页版", icon: "none" });
        }
      },
      fail: (err) => this.showError(err),
      complete: () => wx.hideLoading()
    });
  }
});
