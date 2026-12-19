package com.modernchat.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.modernchat.mobile.adapter.FilePickerModule
import com.modernchat.mobile.adapter.ImagePickerModule
import com.modernchat.mobile.adapter.MediaModule
import com.modernchat.mobile.adapter.NotificationModule
import com.modernchat.mobile.adapter.ScanModule
import com.modernchat.mobile.adapter.KRImageAdapter
import com.modernchat.mobile.adapter.KRLogAdapter
import com.modernchat.mobile.adapter.KRRouterAdapter
import com.modernchat.mobile.adapter.KRThreadAdapter
import com.modernchat.mobile.adapter.KRUncaughtExceptionHandlerAdapter
import com.tencent.kuikly.core.render.android.IKuiklyRenderExport
import com.tencent.kuikly.core.render.android.adapter.KuiklyRenderAdapterManager
import com.tencent.kuikly.core.render.android.css.ktx.toMap
import com.tencent.kuikly.core.render.android.expand.KuiklyRenderViewBaseDelegator
import com.tencent.kuikly.core.render.android.expand.KuiklyRenderViewBaseDelegatorDelegate
import org.json.JSONObject

/**
 * Kuikly 页面容器：整页承载 shared 模块里注册的 Kuikly 页面。
 */
class KuiklyRenderActivity : AppCompatActivity(), KuiklyRenderViewBaseDelegatorDelegate {

    private lateinit var container: ViewGroup
    private val delegator = KuiklyRenderViewBaseDelegator(this)

    private val pageName: String
        get() = intent.getStringExtra(KEY_PAGE_NAME)?.takeIf { it.isNotEmpty() } ?: DEFAULT_PAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hr)

        container = findViewById(R.id.hr_container)
        // 键盘弹起时把底部内边距让给 Kuikly，避免输入框被遮挡
        ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
            view.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            insets
        }
        ViewCompat.requestApplyInsets(container)

        // Android 13+ 通知权限（拒绝也不影响应用内通知条）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATION_PERMISSION)
        }

        initAdapters()
        delegator.onAttach(container, "", pageName, createPageData())
    }

    override fun onResume() {
        super.onResume()
        delegator.onResume()
    }

    override fun onPause() {
        super.onPause()
        delegator.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        delegator.onDetach()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            ImagePickerModule.REQUEST_CODE -> ImagePickerModule.handleResult(this, resultCode, data)
            FilePickerModule.REQUEST_CODE -> FilePickerModule.handleResult(this, resultCode, data)
            ScanModule.REQUEST_CODE -> ScanModule.handleResult(resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MediaModule.REQUEST_AUDIO_PERMISSION) {
            MediaModule.onPermissionResult(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
        }
    }

    /** 注册自定义原生模块（相册选图、文件选择、系统通知、媒体等） */
    override fun registerExternalModule(kuiklyRenderExport: IKuiklyRenderExport) {
        kuiklyRenderExport.moduleExport("ImagePickerModule") { ImagePickerModule() }
        kuiklyRenderExport.moduleExport("FilePickerModule") { FilePickerModule() }
        kuiklyRenderExport.moduleExport("NotificationModule") { NotificationModule() }
        kuiklyRenderExport.moduleExport("MediaModule") { MediaModule() }
        kuiklyRenderExport.moduleExport("ScanModule") { ScanModule() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK &&
            event.action == KeyEvent.ACTION_UP &&
            delegator.onBackPressed()
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun initAdapters() {
        with(KuiklyRenderAdapterManager) {
            krImageAdapter = KRImageAdapter(this@KuiklyRenderActivity)
            krLogAdapter = KRLogAdapter
            krUncaughtExceptionHandlerAdapter = KRUncaughtExceptionHandlerAdapter
            krRouterAdapter = KRRouterAdapter
            krThreadAdapter = KRThreadAdapter()
        }
    }

    private fun createPageData(): Map<String, Any> {
        val data = mutableMapOf<String, Any>()
        intent.getStringExtra(KEY_PAGE_DATA)?.let { json ->
            runCatching { JSONObject(json).toMap() }.onSuccess { data.putAll(it) }
        }
        data[KEY_APP_ID] = BUILD_APP_ID
        return data
    }

    companion object {

        private const val KEY_PAGE_NAME = "pageName"
        private const val KEY_PAGE_DATA = "pageData"
        private const val KEY_APP_ID = "appId"
        private const val BUILD_APP_ID = 1
        private const val REQUEST_NOTIFICATION_PERMISSION = 0x4D45

        /** 宿主未指定页面时加载的默认页面，与 shared 中 @Page("router") 对应 */
        private const val DEFAULT_PAGE = "router"

        fun start(context: Context, pageName: String, pageData: JSONObject = JSONObject()) {
            val intent = Intent(context, KuiklyRenderActivity::class.java)
            intent.putExtra(KEY_PAGE_NAME, pageName)
            intent.putExtra(KEY_PAGE_DATA, pageData.toString())
            context.startActivity(intent)
        }
    }
}