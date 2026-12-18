package com.modernchat.h5

import com.modernchat.h5.module.FilePickerModule
import com.modernchat.h5.module.ImagePickerModule
import com.modernchat.h5.module.KRRouterModule
import com.modernchat.h5.module.MediaModule
import com.modernchat.h5.module.NotificationModule
import com.tencent.kuikly.core.render.web.IKuiklyRenderExport
import com.tencent.kuikly.core.render.web.expand.KuiklyRenderViewDelegatorDelegate
import com.tencent.kuikly.core.render.web.ktx.SizeI
import com.tencent.kuikly.core.render.web.runtime.web.expand.KuiklyRenderViewDelegator

/**
 * H5 宿主代理：创建 Web 渲染视图并注册 ModernChat 自定义模块
 * （路由、选图、选文件、系统通知、媒体打开）。
 */
class KuiklyWebRenderViewDelegator : KuiklyRenderViewDelegatorDelegate {

    private val delegate = KuiklyRenderViewDelegator(this)

    fun init(
        containerId: String,
        pageName: String,
        pageData: Map<String, Any>,
        size: SizeI,
    ) {
        delegate.onAttach(containerId, pageName, pageData, size)
    }

    fun resume() {
        delegate.onResume()
    }

    fun pause() {
        delegate.onPause()
    }

    fun detach() {
        delegate.onDetach()
    }

    override fun registerExternalModule(kuiklyRenderExport: IKuiklyRenderExport) {
        super.registerExternalModule(kuiklyRenderExport)
        kuiklyRenderExport.moduleExport(KRRouterModule.MODULE_NAME) { KRRouterModule() }
        kuiklyRenderExport.moduleExport(ImagePickerModule.MODULE_NAME) { ImagePickerModule() }
        kuiklyRenderExport.moduleExport(FilePickerModule.MODULE_NAME) { FilePickerModule() }
        kuiklyRenderExport.moduleExport(NotificationModule.MODULE_NAME) { NotificationModule() }
        kuiklyRenderExport.moduleExport(MediaModule.MODULE_NAME) { MediaModule() }
    }
}
