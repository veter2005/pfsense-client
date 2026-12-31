package cc.vmukha.pfsense.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Чем приложение входит в pfREST. */
@Serializable
sealed interface Credentials {
    /** Ключ API в заголовке X-API-Key. */
    @Serializable @SerialName("key")
    data class ApiKey(val key: String) : Credentials {
        override fun toString() = "ApiKey(***)"
    }

    /** Логин и пароль: по ним приложение получает JWT и обновляет его, когда срок подходит к концу. */
    @Serializable @SerialName("password")
    data class Password(val username: String, val password: String) : Credentials {
        override fun toString() = "Password($username, ***)"
    }

    /** Текст ошибки ввода или null, если данные можно отправлять. */
    fun problem(): String? = when (this) {
        // Заголовок HTTP допускает только печатные символы ASCII.
        is ApiKey -> if (key.isEmpty() || key.any { it !in '!'..'~' }) "Ключ API пустой или содержит недопустимые символы." else null
        is Password -> when {
            username.isBlank() -> "Введите имя пользователя."
            ':' in username -> "Имя пользователя не может содержать двоеточие."
            password.isEmpty() -> "Введите пароль."
            else -> null
        }
    }

    companion object {
        private val json = Json { classDiscriminator = "type" }

        fun encode(c: Credentials): ByteArray = json.encodeToString(serializer(), c).toByteArray()

        /** Версия 0.1 хранила просто ключ, без JSON. */
        fun decode(bytes: ByteArray): Credentials {
            val text = String(bytes)
            return if (text.startsWith("{")) json.decodeFromString(serializer(), text) else ApiKey(text)
        }
    }
}
