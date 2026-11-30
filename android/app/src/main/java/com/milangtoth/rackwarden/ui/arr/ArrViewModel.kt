package com.milangtoth.rackwarden.ui.arr

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.data.repository.MediaArrRepository
import com.milangtoth.rackwarden.data.repository.ServicesRepository
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.util.ErrorHandler
import com.milangtoth.rackwarden.util.ServiceType
import com.milangtoth.rackwarden.util.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Drives the shared Servarr screens for Lidarr, Sonarr or Radarr. */
@HiltViewModel
class ArrViewModel @Inject constructor(
    private val repository: MediaArrRepository,
    private val servicesRepository: ServicesRepository,
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    val instanceId: String = checkNotNull(savedStateHandle["instanceId"])
    val serviceType: ServiceType = ServiceType.fromStoredName(savedStateHandle.get<String>("serviceType"))

    private val _manager = MutableStateFlow<ArrManager?>(null)
    val manager: StateFlow<ArrManager?> = _manager
    private val _library = MutableStateFlow<UiState<List<ArrItem>>>(UiState.Loading)
    val library: StateFlow<UiState<List<ArrItem>>> = _library
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing
    private val _version = MutableStateFlow<String?>(null)
    val version: StateFlow<String?> = _version
    private var job: Job? = null

    val instances: StateFlow<List<ServiceInstance>> = servicesRepository.instancesByType
        .map { it[serviceType].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
            val manager = _manager.value ?: arrManager(serviceType, repository.arrConnection(instanceId))
            if (manager == null) {
                _library.value = UiState.Error(context.getString(R.string.error_unknown))
                return
            }
            _manager.value = manager
            _library.value = UiState.Success(manager.library())
            servicesRepository.markInstanceReachable(instanceId)
            _version.value = manager.version()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _library.value = UiState.Error(ErrorHandler.getMessage(context, e)) { refresh() }
        } finally {
            _isRefreshing.value = false
        }
    }

    fun message(error: Exception): String = ErrorHandler.getMessage(context, error)
}
