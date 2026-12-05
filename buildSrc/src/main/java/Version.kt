/**
 * 统一管理构建版本号，避免各模块版本漂移。
 *
 * Kuikly 制品版本号规则：${Kuikly 版本}-${Kotlin 版本}，
 * core / core-ksp / core-annotations / core-render-android / core-gradle-plugin 必须使用同一版本。
 */
object Version {

    private const val KUIKLY_VERSION = "2.32.0"
    private const val KOTLIN_VERSION = "2.0.21"

    /** 网络层 Ktor 版本 */
    const val KTOR_VERSION = "3.0.3"

    fun getKuiklyVersion(): String {
        return "$KUIKLY_VERSION-$KOTLIN_VERSION"
    }
}

object BuildPlugin {
    val kuikly by lazy {
        "com.tencent.kuikly-open:core-gradle-plugin:${Version.getKuiklyVersion()}"
    }
}