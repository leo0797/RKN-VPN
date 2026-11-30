package app.rkn.vpn.core

import java.net.Authenticator
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Учётные данные локального mixed-port для java.net.Authenticator.
 *
 * Для HTTPS через HTTP-прокси Java отправляет CONNECT без заголовка
 * Proxy-Authorization, поэтому выставление его через setRequestProperty не
 * работает и ядро возвращает 407. SOCKS5-авторизацию Java запрашивает через
 * Authenticator — используем её. Данные отдаём только для петлевого адреса и
 * порта текущей сессии, чтобы не утечь в другой прокси.
 */
internal object LocalProxyAuth : Authenticator() {
    private data class Credentials(val user: String, val password: String)

    private val sessions = ConcurrentHashMap<Int, Credentials>()

    fun configure(port: Int, user: String, password: String) {
        sessions[port] = Credentials(user, password)
    }

    fun clear() = sessions.clear()

    override fun getPasswordAuthentication(): PasswordAuthentication? {
        if (requestingHost != "127.0.0.1" && requestingHost != "localhost") return null
        val session = sessions[requestingPort] ?: return null
        if (session.user.isBlank()) return null
        return PasswordAuthentication(session.user, session.password.toCharArray())
    }
}

/**
 * Локальный mixed-port mihomo с учётными данными текущей сессии.
 *
 * Приложение исключено из собственного TUN (иначе петля), поэтому запросы
 * панели подписки и GitHub идут напрямую. Если domain заблокирован сетью,
 * повторяем тот же запрос через локальный прокси ядра — тогда трафик идёт
 * через выбранный outbound и не зависит от блокировок провайдера.
 */
data class LocalProxy(
    val port: Int,
    val user: String,
    val password: String
) {
    private val javaProxy: Proxy =
        Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))

    /** Открывает соединение через mixed-port с SOCKS5-авторизацией сессии. */
    fun open(url: URL): HttpURLConnection {
        LocalProxyAuth.configure(port, user, password)
        configureAuth()
        return url.openConnection(javaProxy) as HttpURLConnection
    }

    companion object {
        /** Ставим authenticator перед каждым запросом: он один на процесс. */
        fun configureAuth() {
            Authenticator.setDefault(LocalProxyAuth)
        }

        /** Вызывается при остановке VPN, чтобы не оставлять данные сессии. */
        fun clearCredentials() = LocalProxyAuth.clear()
    }
}
