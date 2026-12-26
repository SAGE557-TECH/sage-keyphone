package com.sage.keyphone.ui.tv

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 看电视的播放页（v1.4.1）：横屏全屏 WebView 打开频道的直播网页。
 *
 * 照 elder-launcher 的 WebViewActivity 提取播放核心：
 * - 桌面浏览器 UA + 自动播放（mediaPlaybackRequiresUserGesture=false），央视频/央视网页面才肯直接播；
 * - 页面加载完后注入脚本，找到 video 元素后尝试点它附近的「全屏」按钮 / 调 requestFullscreen；
 * - 直接 requestFullscreen 往往没有用户手势而被拒：脚本通过 JS 桥通知本页，本页向 WebView
 *   `dispatchKeyEvent(KEYCODE_F)`，脚本在 keydown 里完成点击——这时就在用户手势上下文里了；
 * - WebChromeClient 的 onShowCustomView 把播放器全屏画面挂到 content 上（覆盖整屏）；
 * - 左上角常驻「退出」按钮（不会随全屏视频被盖掉），红键 / 系统返回也可退出。
 *
 * 权限：需要 INTERNET（WebView 联网加载直播页）。
 */
class TvPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        private const val TAG = "SageTv"
        private const val MAX_FULLSCREEN_TRY = 10
        private const val FULLSCREEN_RETRY_MS = 1200L

        /** 桌面 Chrome UA：移动 UA 常被直播页拦或只给低清/下载页 */
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36"

        /** 允许页面缩放（有些直播页写死 viewport 禁止缩放，老人看不清按钮） */
        private const val VIEWPORT_JS = "var mv=document.querySelector('meta[name=viewport]');" +
            "if(mv){mv.content='width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes';}" +
            "else{var m=document.createElement('meta');m.name='viewport';" +
            "m.content='width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes';" +
            "document.head.appendChild(m);}"

        /**
         * 自动全屏脚本（elder-launcher 思路精简）：
         * 找到 video → 监听 play → 请原生侧补一次 F 键 → keydown 里先点全屏按钮、再退到 requestFullscreen；
         * 另有 1.5 秒循环兜底（点播页先有封面、播放器后加载的情况下也能追上）。
         */
        private const val FULLSCREEN_JS = """
(function(){
  if (window.__sageTvInjected) { return; }
  window.__sageTvInjected = true;
  var fsDone = false, btnClicked = false, foundVideo = null, tryCount = 0, keyRequested = false, keyDispatched = false;
  var MAX_TRY = 40, tapCount = 0;
  function log(m){ try { SageTv.log(m); } catch(e) {} }
  log('injected ' + location.href);
  document.addEventListener('fullscreenchange', function(){
    if (document.fullscreenElement) { fsDone = true; log('fullscreen on: ' + document.fullscreenElement.tagName); }
  });
  function removeTapZone(){ var z = document.getElementById('__sage_tv_tap'); if (z) { try { z.remove(); } catch(e) {} } }
  function ensureTapZone(){
    if (fsDone || window.__sageTvFs) { removeTapZone(); return; }
    if (document.getElementById('__sage_tv_tap')) return;
    var z = document.createElement('div');
    z.id = '__sage_tv_tap';
    z.style.cssText = 'position:fixed;right:0;bottom:0;width:72px;height:72px;z-index:2147483646;background:rgba(0,0,0,0.001);';
    function onTouch(e){
      if (e && e.preventDefault) e.preventDefault();
      if (e && e.stopPropagation) e.stopPropagation();
      if (fsDone || window.__sageTvFs || document.fullscreenElement) return;
      foundVideo = foundVideo || document.querySelector('video');
      log('tap zone touched -> requestFs');
      requestFs();
    }
    z.addEventListener('touchstart', onTouch, {passive: false});
    z.addEventListener('click', onTouch, true);
    (document.documentElement || document.body).appendChild(z);
    log('tap zone added');
  }
  var lastZoneTap = 0;
  function tryTapZone(){
    if (fsDone || window.__sageTvFs) { removeTapZone(); return; }
    ensureTapZone();
    var now = Date.now();
    if (now - lastZoneTap < 700) return;
    lastZoneTap = now;
    var fx = (window.innerWidth - 36) / window.innerWidth;
    var fy = (window.innerHeight - 36) / window.innerHeight;
    if (!(fx > 0 && fx < 1 && fy > 0 && fy < 1)) return;
    log('tap zone fs @ ' + fx.toFixed(3) + ',' + fy.toFixed(3));
    try { SageTv.tapFullscreen(fx, fy); } catch(e) {}
  }
  function findContainer(v){
    var el = v;
    for (var i = 0; i < 5; i++) {
      if (!el) break;
      var c = (el.className || '').toString();
      if (c.indexOf('player') !== -1 || c.indexOf('Player') !== -1 ||
          c.indexOf('video') !== -1 || c.indexOf('Video') !== -1) return el;
      el = el.parentElement;
    }
    return v.parentElement || v;
  }
  function clickFs(){
    if (window.__sageTvFs || fsDone || btnClicked || !foundVideo) return false;
    var box = findContainer(foundVideo);
    var sels = ['[title*="全屏"]','[aria-label*="全屏"]','.iqp-btn-fullscreen','.txp_btn_fullscreen',
      '.bpx-player-ctrl-full','.prism-fullscreen-btn','.ytp-fullscreen-button','.vjs-fullscreen-control',
      '[class*="fullscreen"]','[class*="Fullscreen"]','[class*="full-screen"]','[class*="FullScreen"]',
      '[class*="player-full"]','[class*="player-fullscreen"]','button[title*="full"]',
      '[aria-label*="fullscreen"]','[aria-label*="Fullscreen"]'];
    for (var i = 0; i < sels.length; i++) {
      try {
        var el = box.querySelector(sels[i]);
        if (!el) continue;
        var c = (el.className || '').toString();
        if (/search|nav/i.test(c)) continue;
        var r = el.getBoundingClientRect();
        if (r.width > 4 && r.height > 4 && window.innerWidth > 0 && window.innerHeight > 0) {
          // 真机（ColorOS / 新版 WebView）上 el.click() 不在手势上下文里，requestFullscreen 会被拒；
          // 让原生侧按这个点在 WebView 上派发一次真实触摸（受信任手势），再触发全屏就稳了
          var fx = (r.left + r.width / 2) / window.innerWidth;
          var fy = (r.top + r.height / 2) / window.innerHeight;
          if (fx > 0.01 && fx < 0.99 && fy > 0.01 && fy < 0.99) {
            tapCount++;
            log('tap fs ' + sels[i] + ' @ ' + fx.toFixed(3) + ',' + fy.toFixed(3) + ' #' + tapCount);
            try { SageTv.tapFullscreen(fx, fy); } catch(e) { el.click(); }
          } else {
            el.click();
            log('click fs(out of view) ' + sels[i]);
          }
        } else {
          el.click();
          log('click fs ' + sels[i]);
        }
        btnClicked = true;
        setTimeout(function(){ if (!fsDone) btnClicked = false; }, 2500);
        return true;
      } catch(e) {}
    }
    return false;
  }
  function requestFs(){
    if (fsDone) return;
    var v = foundVideo || document.querySelector('video');
    if (!v || v.readyState < 2) return;
    try {
      var p = null;
      if (v.requestFullscreen) p = v.requestFullscreen();
      else if (v.webkitRequestFullscreen) { v.webkitRequestFullscreen(); return; }
      else if (v.webkitEnterFullscreen) { v.webkitEnterFullscreen(); return; }
      if (p && p.then) p.then(function(){ fsDone = true; log('requestFullscreen ok'); }).catch(function(){});
    } catch(e) {}
  }
  function requestKey(){
    if (fsDone || keyRequested || keyDispatched || window.__sageTvFs) return;
    keyDispatched = true;
    try { SageTv.onVideoPlaying(); } catch(e) {}
  }
  function scan(){
    if (fsDone) return null;
    var list = document.querySelectorAll('video');
    if (tryCount === 1) log('scan #1 videos=' + list.length);
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if (!v.__sageTvSeen) {
        v.__sageTvSeen = true;
        v.muted = false;
        v.volume = 1.0;
        v.setAttribute('playsinline', '');
        v.setAttribute('webkit-playsinline', '');
        v.addEventListener('play', function(){ foundVideo = this; keyDispatched = false; requestKey(); });
        v.addEventListener('loadedmetadata', function(){ foundVideo = this; });
      }
      if (v.readyState >= 2 && !v.paused) { foundVideo = v; requestKey(); }
    }
    return foundVideo;
  }
  document.addEventListener('keydown', function(e){
    if (e.key === 'f' || e.key === 'F' || e.keyCode === 70) {
      e.preventDefault();
      e.stopPropagation();
      if (fsDone || window.__sageTvFs) return;
      if (!foundVideo) scan();
      if (!foundVideo) return;
      btnClicked = false;
      if (!clickFs()) requestFs();
      if (!fsDone) requestFs();
    }
  }, true);
  function loop(){
    tryCount++;
    if (window.__sageTvFs || fsDone) { removeTapZone(); setTimeout(loop, 2500); return; }
    if (tryCount > MAX_TRY) { removeTapZone(); return; }
    scan();
    if (foundVideo) {
      // 先找页面自己的全屏按钮（Video.js / 各播放器）；找不到（例如央视频播放器没有按钮）
      // 就靠右下角的透明触区 + 原生真实触摸触发 requestFullscreen
      if (!clickFs()) tryTapZone();
      if (!fsDone && tryCount >= 2 && tryCount % 3 === 0) requestFs();
    }
    setTimeout(loop, 1500);
  }
  setTimeout(loop, 700);
  try {
    (new MutationObserver(function(){
      if (!fsDone && !window.__sageTvFs) { scan(); if (foundVideo && !document.getElementById('__sage_tv_tap')) tryTapZone(); }
    })).observe(document.body || document.documentElement, { childList: true, subtree: true });
  } catch(e) {}
})();
        """

        private fun log(message: String) = Log.d(TAG, message)
    }

    private lateinit var webView: WebView
    private lateinit var content: FrameLayout
    private val keyHandler = Handler(Looper.getMainLooper())
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenActive = false
    private var fullscreenAttempts = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val url = intent.getStringExtra(EXTRA_URL) ?: run { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        content = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        if (com.sage.keyphone.BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addJavascriptInterface(TvBridge(), "SageTv")
            settings.apply {
                userAgentString = DESKTOP_UA
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                allowFileAccess = false
                databaseEnabled = false
                cacheMode = WebSettings.LOAD_DEFAULT
                // 看直播不缩放画面：防止老人误触双指缩放后画面跑偏
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    super.onPageFinished(view, pageUrl)
                    log("onPageFinished: $pageUrl")
                    fullscreenAttempts = 0
                    view?.evaluateJavascript(VIEWPORT_JS, null)
                    view?.evaluateJavascript(FULLSCREEN_JS, null)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        log("onReceivedError: ${error?.description}")
                        Toast.makeText(this@TvPlayerActivity, "网页加载失败，请检查网络", Toast.LENGTH_LONG).show()
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null || callback == null) return
                    if (fullscreenView != null) exitFullscreen()
                    fullscreenView = view
                    fullscreenCallback = callback
                    fullscreenActive = true
                    content.removeAllViews()
                    content.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    webView.evaluateJavascript("window.__sageTvFs=true;", null)
                    hideSystemBars()
                    log("onShowCustomView: fullscreen on")
                }

                override fun onHideCustomView() {
                    log("onHideCustomView")
                    exitFullscreen()
                }
            }
        }
        content.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // 左上角常驻退出按钮：全屏视频铺满时也在最上层，触摸用户不用记返回手势
        val exit = TextView(this).apply {
            text = "✕ 退出"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 0, 0, 0))
                cornerRadius = dp(20).toFloat()
            }
            setOnClickListener { finish() }
        }
        root.addView(
            exit,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(14), dp(12), 0, 0) }
        )
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreenView != null) {
                    exitFullscreen()
                } else if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        webView.loadUrl(url)
    }

    /** 播放器进入全屏（onShowCustomView）后的退出：把 WebView 放回 content，回调系统 */
    private fun exitFullscreen() {
        val view = fullscreenView ?: return
        content.removeView(view)
        fullscreenView = null
        fullscreenActive = false
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        if (::webView.isInitialized && webView.parent == null) {
            content.removeAllViews()
            content.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            runCatching { webView.evaluateJavascript("window.__sageTvFs=false;", null) }
        }
        hideSystemBars()
    }

    /**
     * 向 WebView 补发 F 键：脚本的 keydown 监听收到后，把点击全屏按钮 / requestFullscreen
     * 放在「用户按键」的上下文里执行，浏览器才允许进入全屏。
     * 每次页面加载后最多试 [MAX_FULLSCREEN_TRY] 次；全屏一旦出现就停。
     */
    private fun dispatchFullscreenKey() {
        if (fullscreenActive || !::webView.isInitialized) return
        if (fullscreenAttempts >= MAX_FULLSCREEN_TRY) return
        fullscreenAttempts++
        Log.d(TAG, "dispatch F key attempt #$fullscreenAttempts")
        runCatching {
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F))
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F))
        }
        if (!fullscreenActive && fullscreenAttempts < MAX_FULLSCREEN_TRY) {
            keyHandler.postDelayed({
                if (!fullscreenActive && !isFinishing && !isDestroyed) dispatchFullscreenKey()
            }, FULLSCREEN_RETRY_MS)
        }
    }

    /** 用户轻点画面时也算一次真实手势：补一发 F 键让全屏更容易成功 */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!fullscreenActive && ev.action == MotionEvent.ACTION_UP && fullscreenAttempts == 0) {
            dispatchFullscreenKey()
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            hideSystemBars()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // 红键 = 直接退出看电视（挂断键语义：退出这个播放页）
        if (keyCode == KeyEvent.KEYCODE_ENDCALL) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        if (::webView.isInitialized) runCatching { webView.resumeTimers() }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) runCatching { webView.onResume() }
        hideSystemBars()
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) runCatching { webView.onPause() }
    }

    override fun onStop() {
        super.onStop()
        // 退到后台暂停页面计时器，直播声音不会跟着进别人应用
        if (::webView.isInitialized) runCatching { webView.pauseTimers() }
    }

    override fun onDestroy() {
        keyHandler.removeCallbacksAndMessages(null)
        fullscreenCallback = null
        fullscreenView = null
        if (::webView.isInitialized) {
            runCatching {
                content.removeAllViews()
                webView.stopLoading()
                webView.clearHistory()
                webView.clearCache(true)
                webView.destroy()
            }
        }
        super.onDestroy()
    }

    /** JS 桥：脚本只用来通知「视频开始播了」，其余日志只进 logcat */
    inner class TvBridge {
        @JavascriptInterface
        fun log(message: String) {
            Log.d(TAG, "[JS] $message")
        }

        @JavascriptInterface
        fun onVideoPlaying() {
            runOnUiThread {
                Log.d(TAG, "onVideoPlaying -> dispatch F (fullscreen=$fullscreenActive)")
                if (!fullscreenActive) dispatchFullscreenKey()
            }
        }

        /**
         * 脚本找到全屏按钮后，把按钮中心（视口归一化坐标 0~1）交给原生侧，
         * 由原生在 WebView 上派发一次真实触摸——真机新版 WebView 只认受信任手势调用全屏。
         */
        @JavascriptInterface
        fun tapFullscreen(fx: Double, fy: Double) {
            Log.d(TAG, "[JS→Android] tapFullscreen($fx, $fy)")
            runOnUiThread { tapWebViewAt(fx, fy) }
        }
    }

    private fun tapWebViewAt(fx: Double, fy: Double) {
        if (!::webView.isInitialized || fullscreenActive) return
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return
        val x = (fx.coerceIn(0.0, 1.0) * w).toFloat()
        val y = (fy.coerceIn(0.0, 1.0) * h).toFloat()
        val downTime = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val accepted = runCatching { webView.dispatchTouchEvent(down) }.getOrDefault(false)
        down.recycle()
        Log.d(TAG, "tapWebViewAt($x, $y) in ${w}x$h downAccepted=$accepted")
        keyHandler.postDelayed({
            if (!::webView.isInitialized || fullscreenActive || isDestroyed) return@postDelayed
            val up = MotionEvent.obtain(downTime, downTime + 60L, MotionEvent.ACTION_UP, x, y, 0)
            runCatching { webView.dispatchTouchEvent(up) }
            up.recycle()
        }, 60L)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
