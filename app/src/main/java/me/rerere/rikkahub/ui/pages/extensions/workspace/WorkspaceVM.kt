package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.ChatService

class WorkspaceVM(
    private val app: Application,
    private val repository: WorkspaceRepository,
    private val terminalSessionManager: WorkspaceTerminalSessionManager,
    private val backgroundShellManager: BackgroundShellManager,
    private val chatService: ChatService,
) : ViewModel() {
    val workspaces = repository.listFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val sharedRootfsProgress = repository.sharedRootfsProgress
    val sharedRootfsError = repository.sharedRootfsError
    val sharedRootfsReady = repository.sharedRootfsReady

    fun refreshSharedRootfsStatus() {
        repository.refreshSharedRootfsStatus()
    }

    fun reinstallSharedRootfs(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                repository.reinstallEmbeddedSharedRootfs(appContext)
                val error = repository.sharedRootfsError.value
                if (!error.isNullOrBlank()) {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_rootfs_reinstall_failed, error))
                } else if (repository.sharedRootfsReady.value) {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_rootfs_ready))
                } else {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_rootfs_not_ready))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(
                    app.getString(
                        R.string.kairos_i18n_ws_toast_rootfs_reinstall_failed,
                        e.message ?: app.getString(R.string.kairos_i18n_ws_unknown_error),
                    )
                )
            }
        }
    }

    fun dismissSharedRootfsError() {
        repository.dismissSharedRootfsError()
    }

    fun create(name: String) {
        viewModelScope.launch {
            try {
                val created = repository.create(name)
                showToast(app.getString(R.string.kairos_i18n_ws_toast_created, created.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(
                    app.getString(
                        R.string.kairos_i18n_ws_toast_create_failed,
                        e.message ?: app.getString(R.string.kairos_i18n_ws_unknown_error),
                    )
                )
            }
        }
    }

    fun rename(workspace: WorkspaceEntity, name: String) {
        viewModelScope.launch {
            try {
                val finalName = name.trim().ifBlank { workspace.name }
                if (repository.rename(workspace.id, name)) {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_renamed, finalName))
                } else {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_rename_not_found))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(
                    app.getString(
                        R.string.kairos_i18n_ws_toast_rename_failed,
                        e.message ?: app.getString(R.string.kairos_i18n_ws_unknown_error),
                    )
                )
            }
        }
    }

    private val _deleteFailure = MutableStateFlow<WorkspaceDeleteFailure?>(null)
    val deleteFailure = _deleteFailure.asStateFlow()

    fun dismissDeleteFailure() {
        _deleteFailure.value = null
    }

    fun delete(workspace: WorkspaceEntity, force: Boolean = false) {
        viewModelScope.launch {
            try {
                if (!workspace.isSandbox() || force) {
                    chatService.deleteConversationsOfWorkspace(workspace.id)
                }
                terminalSessionManager.closeWorkspace(workspace.root)
                backgroundShellManager.killWorkspace(workspace.id)
                val deleted = repository.delete(workspace.id, force)
                if (deleted) {
                    if (workspace.isSandbox() && !force) {
                        chatService.deleteConversationsOfWorkspace(workspace.id)
                    }
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_deleted, workspace.name))
                } else {
                    showToast(app.getString(R.string.kairos_i18n_ws_toast_delete_not_found))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (workspace.isSandbox() && !force) {
                    _deleteFailure.value = WorkspaceDeleteFailure(
                        workspace = workspace,
                        error = error.toWorkspaceError(R.string.workspace_sandbox_delete_failed),
                    )
                } else {
                    showToast(
                        app.getString(
                            R.string.kairos_i18n_ws_toast_delete_failed,
                            error.message ?: app.getString(R.string.kairos_i18n_ws_unknown_error),
                        )
                    )
                }
            }
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
    }
}

data class WorkspaceDeleteFailure(val workspace: WorkspaceEntity, val error: WorkspaceError)
