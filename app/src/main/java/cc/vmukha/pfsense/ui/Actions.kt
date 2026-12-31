package cc.vmukha.pfsense.ui

import cc.vmukha.pfsense.domain.ActionResult
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.Credentials
import cc.vmukha.pfsense.domain.FirewallActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Что пользователь подтверждает: описание, предупреждения и само действие. */
data class ActionPlan(
    val title: String,
    val lines: List<String>,
    val confirm: String,
    val warnings: List<String> = emptyList(),
    /** Если не null, действие запрещено, и диалог показывает только причину. */
    val blocked: String? = null,
    val run: suspend (FirewallActions) -> ActionResult,
    /** Что обновить после действия, даже неудачного: состояние на pfSense могло измениться. */
    val after: () -> Unit = {},
)

sealed interface ActionState {
    data object Idle : ActionState
    data class Confirm(val plan: ActionPlan) : ActionState
    data class Running(val plan: ActionPlan) : ActionState
    data class Done(val title: String, val result: ActionResult) : ActionState
    data class Failed(val title: String, val message: String, val hint: String) : ActionState
}

/**
 * Ключ для действий. Реализация в приложении хранит его зашифрованным и открывает биометрией
 * на каждое действие; в тестах её подменяют.
 */
interface ActionKeys {
    val biometricAvailable: Boolean
    suspend fun hasKey(): Boolean
    /** Проверяет данные входа запросом без изменений и сохраняет их. false, если биометрию отменили. */
    suspend fun save(credentials: Credentials): Boolean
    suspend fun delete()
    suspend fun allowWanLan(): Boolean
    suspend fun setAllowWanLan(allow: Boolean)
    /** Открывает ключ биометрией. null, если пользователь отменил. */
    suspend fun unlock(title: String): FirewallActions?
}

/** Одно действие за раз: пока оно выполняется, новое не начнётся. */
class ActionsController(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<ActionState>(ActionState.Idle)
    val state: StateFlow<ActionState> = _state.asStateFlow()

    fun propose(plan: ActionPlan) {
        if (_state.value is ActionState.Running) return
        _state.value = ActionState.Confirm(plan)
    }

    fun dismiss() {
        if (_state.value !is ActionState.Running) _state.value = ActionState.Idle
    }

    fun execute(plan: ActionPlan, unlock: suspend () -> FirewallActions?) {
        if (_state.value is ActionState.Running || plan.blocked != null) return
        _state.value = ActionState.Running(plan)
        scope.launch {
            var started = false
            _state.value = try {
                val actions = unlock()
                if (actions == null) ActionState.Idle
                else {
                    started = true
                    ActionState.Done(plan.title, plan.run(actions))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendException.Refused) {
                ActionState.Failed(plan.title, e.message.orEmpty(), "На pfSense ничего не изменено.")
            } catch (e: BackendException.Unverified) {
                ActionState.Failed(plan.title, e.message.orEmpty(), "Изменение могло дойти до pfSense.")
            } catch (e: BackendException) {
                ActionState.Failed(
                    plan.title, e.message.orEmpty(),
                    if (started) "Запрос мог дойти до pfSense. Обновите список и проверьте состояние." else "На pfSense ничего не изменено.",
                )
            } catch (e: Exception) {
                ActionState.Failed(plan.title, "Непредвиденная ошибка: ${e.javaClass.simpleName}", "Обновите список и проверьте состояние.")
            }
            if (started) plan.after()
        }
    }
}
