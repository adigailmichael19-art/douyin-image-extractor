// OmniMedia 6.0 最小小程序参考客户端。
// 使用前请在「微信开发者工具」替换 apiBase 为你已完成 ICP 备案的 HTTPS 域名，
// 并在小程序后台配置 request/downloadFile 合法域名、用户隐私保护指引与服务类目。
App({
  globalData: {
    apiBase: "https://your-domain.example",
    token: "",
    user: null
  },
  onLaunch() {
    // 登录由 pages/index/index.js 在页面加载时发起，未配置微信凭据时后端返回 503。
  }
});
