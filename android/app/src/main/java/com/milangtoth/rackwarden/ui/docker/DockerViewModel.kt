package com.milangtoth.rackwarden.ui.docker

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milangtoth.rackwarden.data.repository.ServicesRepository
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.util.ErrorHandler
import com.milangtoth.rackwarden.util.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Drives the shared Docker screens for whichever manager the instance is. */
@HiltViewModel
class DockerViewModel @Inject constructor(
    private val factory: DockerManagerFactory,
    private val servicesRepository: ServicesRepository,
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    val instanceId: String = checkNotNull(savedStateHandle["instanceId"])

    private val _manager = MutableStateFlow<DockerManager?>(null)
    val manager: StateFlow<DockerManager?> = _manager
    private val _state = MutableStateFlow<UiState<DockerSnapshot>>(UiState.Loading)
    val state: StateFlow<UiState<DockerSnapshot>> = _state
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing
    private var job: Job? = null

    private val _instance = MutableStateFlow<ServiceInstance?>(null)

    /** The other instances of the same service, for the picker. */
    val instances: StateFlow<List<ServiceInstance>> = combine(servicesRepository.instancesByType, _instance) { all, instance ->
        instance?.let { all[it.type].orEmpty() }.orEmpty()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _isRefreshing.value = true
        try {
            val manager = _manager.value ?: servicesRepository.getInstance(instanceId)?.let { instance ->
                _instance.value = instance
                factory.create(instance.type, instanceId)
            }
            if (manager == null) {
                _state.value = UiState.Error(context.getString(com.milangtoth.rackwarden.R.string.error_unknown))
                return
            }
            _manager.value = manager
            _state.value = UiState.Success(manager.load())
            servicesRepository.markInstanceReachable(instanceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = UiState.Error(ErrorHandler.getMessage(context, e)) { refresh() }
        } finally {
            _isRefreshing.value = false
        }
    }

    fun message(error: Exception): String = ErrorHandler.getMessage(context, error)

    fun confirmation(title: Int, name: String, message: Int, button: Int) =
        DockerConfirmation(context.getString(title, name), context.getString(message), context.getString(button))
}
