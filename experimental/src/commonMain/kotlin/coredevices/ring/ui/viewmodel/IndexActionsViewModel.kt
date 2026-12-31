package coredevices.ring.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coredevices.indexai.data.entity.mcp.HttpMcpServerEntity
import coredevices.ring.agent.DefaultCaptureType
import coredevices.ring.agent.IndexActionsRepository
import coredevices.ring.agent.integrations.providers.DefaultDestinationPrompter
import coredevices.ring.agent.integrations.providers.IntegrationProvider
import coredevices.ring.agent.integrations.providers.IntegrationProviderRepository
import coredevices.ring.agent.integrations.providers.IntegrationSupport
import coredevices.ring.agent.pebble_plugin.PluginGrant
import coredevices.ring.agent.pebble_plugin.StorePlugin
import coredevices.ring.data.entity.room.SavedGeofenceLocation
import coredevices.ring.database.Preferences
import coredevices.ring.database.room.repository.GeofenceLocationRepository
import coredevices.ring.database.room.repository.McpServerRepository
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.ui.screens.settings.nothingRoutesToIndexAgent
import coredevices.util.Platform
import coredevices.util.flow.mapState
import coredevices.util.isAndroid
import io.rebble.libpebblecommon.permissions.InstallReview
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

/**
 * State for the Index Agent actions section: built-in actions, plugins, MCP servers and where
 * notes, reminders and list items are saved.
 */
class IndexActionsViewModel(
    private val indexActionsRepository: IndexActionsRepository,
    private val mcpServerRepository: McpServerRepository,
    private val geofenceLocationRepository: GeofenceLocationRepository,
    private val destinations: DestinationCatalog,
    private val providers: IntegrationProviderRepository,
    private val destinationPrompter: DefaultDestinationPrompter,
    private val preferences: Preferences,
    gestureRouting: GestureRoutingPreferences,
    platform: Platform,
) : ViewModel() {
    val agentReachable: StateFlow<Boolean> = gestureRouting.routes.mapState { !nothingRoutesToIndexAgent(it) }
    val contactsDialogSupported: Boolean = platform.isAndroid

    private val _showContactsDialog = MutableStateFlow(false)
    val showContactsDialog = _showContactsDialog.asStateFlow()

    // Eager so the list is loaded before the section is lazily scrolled into view.
    val indexActions = indexActionsRepository.actions.stateIn(
        viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )
    val httpMcpDisabledReason = indexActionsRepository.httpMcpDisabledReason.stateIn(
        viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null
    )
    val plugins = indexActionsRepository.plugins.stateIn(
        viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )
    val httpMcpServers = mcpServerRepository.httpServersFlow().stateIn(
        viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val geofenceLocations = geofenceLocationRepository.getAllFlow().stateIn(
        viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val captureType = preferences.defaultCaptureType
    val noteProvider = providers.selectedNoteProvider
    val reminderProvider = providers.selectedReminderProvider
    val shoppingPluginId = preferences.shoppingPluginId
    fun selectShoppingPlugin(id: String?) = preferences.setShoppingPluginId(id)

    val listProvider = providers.selectedListProvider
    val approvedContactCount: StateFlow<Int> = preferences.approvedBeeperContacts.mapState { it.size }

    // Connecting from a destination sheet is a pick as well as a connect, but the connect flows
    // only report dismissal, so the choice is applied once the provider shows up as connected.
    // Held by id: a store plugin has no provider until it is installed.
    private val pendingNoteConnect = MutableStateFlow<String?>(null)
    private val pendingReminderConnect = MutableStateFlow<String?>(null)
    private val pendingListConnect = MutableStateFlow<String?>(null)

    val noteDestinations: StateFlow<List<DestinationItem>> = destinations
        .items(IntegrationSupport.Note)
        .applyingPendingConnect(pendingNoteConnect, providers::selectNoteProvider)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val reminderDestinations: StateFlow<List<DestinationItem>> = destinations
        .items(IntegrationSupport.Reminder)
        .applyingPendingConnect(pendingReminderConnect, providers::selectReminderProvider)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val listDestinations: StateFlow<List<DestinationItem>> = destinations
        .items(IntegrationSupport.List)
        .applyingPendingConnect(pendingListConnect, providers::selectListProvider)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val lockerPlugins: StateFlow<Set<Uuid>> = destinations.lockerPlugins
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    fun setActionEnabled(name: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { indexActionsRepository.setActionEnabled(name, enabled) }
    }

    fun setHttpServerEnabled(server: HttpMcpServerEntity, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { mcpServerRepository.setHttpServerEnabled(server, enabled) }
    }

    fun saveHttpServer(server: HttpMcpServerEntity) {
        viewModelScope.launch(Dispatchers.IO) { mcpServerRepository.addOrUpdateHttpServer(server) }
    }

    fun deleteHttpServer(server: HttpMcpServerEntity) {
        viewModelScope.launch(Dispatchers.IO) { mcpServerRepository.deleteHttpServer(server) }
    }

    fun setPluginGrantEnabled(pluginUuid: Uuid, grant: PluginGrant, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            indexActionsRepository.setPluginGrantEnabled(pluginUuid, grant, enabled)
        }
    }

    fun setCaptureType(type: DefaultCaptureType) {
        preferences.setDefaultCaptureType(type)
    }

    fun selectNoteProvider(provider: IntegrationProvider) {
        pendingNoteConnect.value = null
        providers.selectNoteProvider(provider)
    }

    fun selectReminderProvider(provider: IntegrationProvider) {
        pendingReminderConnect.value = null
        providers.selectReminderProvider(provider)
    }

    fun selectListProvider(provider: IntegrationProvider) {
        pendingListConnect.value = null
        providers.selectListProvider(provider)
    }

    fun noteConnectStarted(providerId: String) {
        pendingNoteConnect.value = providerId
        destinationPrompter.pickedFromSheet(providerId)
    }

    fun reminderConnectStarted(providerId: String) {
        pendingReminderConnect.value = providerId
        destinationPrompter.pickedFromSheet(providerId)
    }

    fun listConnectStarted(providerId: String) {
        pendingListConnect.value = providerId
        destinationPrompter.pickedFromSheet(providerId)
    }

    suspend fun reviewInstall(plugin: StorePlugin): InstallReview? = destinations.reviewInstall(plugin)

    suspend fun installStorePlugin(plugin: StorePlugin, granted: Map<String, Boolean?>): Boolean {
        val installed = destinations.install(plugin, granted)
        indexActionsRepository.refreshPlugins()
        return installed
    }

    fun refreshAvailableProviders() {
        indexActionsRepository.refreshPlugins()
        destinations.refresh()
    }

    fun showContactsDialog() {
        _showContactsDialog.value = true
    }

    fun closeContactsDialog() {
        _showContactsDialog.value = false
    }

    fun addGeofenceLocation(name: String, lat: Double, long: Double, radiusMeters: Float): Deferred<Unit> {
        return viewModelScope.async {
            geofenceLocationRepository.insertUpdateSaved(
                SavedGeofenceLocation(
                    name = name,
                    lat = lat,
                    long = long,
                    radiusMeters = radiusMeters
                )
            )
        }
    }

    fun updateGeofenceLocation(entity: SavedGeofenceLocation): Deferred<Unit> {
        return viewModelScope.async {
            geofenceLocationRepository.insertUpdateSaved(entity)
        }
    }

    suspend fun geofenceReminderCount(entity: SavedGeofenceLocation): Int =
        geofenceLocationRepository.reminderCount(entity.id)

    /** [deleteReminders] also deletes reminders at the place; otherwise they become timeless. */
    fun deleteGeofenceLocation(entity: SavedGeofenceLocation, deleteReminders: Boolean): Deferred<Unit> {
        return viewModelScope.async {
            if (deleteReminders) {
                geofenceLocationRepository.deleteSavedWithReminders(entity.id)
            } else {
                geofenceLocationRepository.deleteSavedKeepingReminders(entity.id)
            }
        }
    }

    private fun Flow<List<DestinationItem>>.applyingPendingConnect(
        pending: MutableStateFlow<String?>,
        select: (IntegrationProvider) -> Unit,
    ): Flow<List<DestinationItem>> = onEach { items ->
        items.filterIsInstance<DestinationItem.Installed>()
            .firstOrNull { it.connected && it.id == pending.value }
            ?.let {
                select(it.provider)
                pending.value = null
            }
    }
}
