package com.example.system

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import android.util.Log
import com.example.R
import com.example.data.DndDiagnosticsSnapshot
import com.example.data.DndLevel
import com.example.data.PreferencesRepository
import com.example.data.QuietZoneEntity
import com.example.data.QuietZoneRepository
import kotlinx.coroutines.delay

class DndController(
    private val context: Context,
    private val repository: QuietZoneRepository,
    private val preferencesRepository: PreferencesRepository,
    private val scheduler: AutomationScheduler
) {
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val configComponent: ComponentName
        get() = ComponentName(context, ZenRuleConfigActivity::class.java)

    fun hasPolicyAccess(): Boolean = notificationManager.isNotificationPolicyAccessGranted

    suspend fun ensureRuleForZone(zone: QuietZoneEntity): String? {
        if (!hasPolicyAccess() || zone.id == 0L) return zone.zenRuleId

        val expectedConditionId = zoneConditionUri(zone.id)
        val existingRuleId = zone.zenRuleId
        if (!existingRuleId.isNullOrBlank()) {
            val existing = runCatching {
                notificationManager.getAutomaticZenRule(existingRuleId)
            }.onFailure { exc ->
                Log.w(TAG, "Failed to read zen rule $existingRuleId: ${exc.message}")
            }.getOrNull()

            if (existing != null) {
                val conditionMatches = existing.conditionId == expectedConditionId
                if (conditionMatches) {
                    runCatching {
                        notificationManager.updateAutomaticZenRule(existingRuleId, buildRule(zone))
                    }.onFailure { exc ->
                        Log.w(TAG, "Failed to update zen rule $existingRuleId: ${exc.message}")
                    }
                    return existingRuleId
                } else {
                    // Self-heal rules whose conditionId does not match the expected URI
                    runCatching {
                        notificationManager.removeAutomaticZenRule(existingRuleId)
                    }.onFailure { exc ->
                        Log.w(TAG, "Failed to remove mismatched zen rule $existingRuleId: ${exc.message}")
                    }
                }
            }
        }

        val createdId = runCatching {
            notificationManager.addAutomaticZenRule(buildRule(zone))
        }.onFailure { exc ->
            Log.w(TAG, "Failed to create zen rule for ${zone.name}: ${exc.message}")
        }.getOrNull()

        if (!createdId.isNullOrBlank()) {
            repository.updateZenRuleId(zone.id, createdId)
        }
        return createdId
    }

    fun removeRule(ruleId: String?) {
        if (ruleId.isNullOrBlank() || !hasPolicyAccess()) return
        runCatching {
            val existing = notificationManager.getAutomaticZenRule(ruleId)
            val conditionId = existing?.conditionId
            if (conditionId != null) {
                notificationManager.setAutomaticZenRuleState(
                    ruleId,
                    Condition(conditionId, "QuietZone removed", Condition.STATE_FALSE)
                )
            }
            notificationManager.removeAutomaticZenRule(ruleId)
        }.onFailure { exc ->
            Log.w(TAG, "Failed to remove zen rule $ruleId: ${exc.message}")
        }
    }

    /**
     * Reconciles all saved zones against Android DND state, honoring global pause,
     * quick snooze expiration, and per-zone active day/time schedules.
     *
     * Uses AutomaticZenRule with matching Condition URIs as the primary path and
     * falls back directly to setInterruptionFilter if a device/OEM blocks or ignores
     * the rule state change.
     */
    suspend fun reconcileActiveZones(
        isAutomationPaused: Boolean,
        snoozeUntilMillis: Long = 0L
    ): DndReconcileResult {
        if (!hasPolicyAccess()) {
            return DndReconcileResult.MissingPermission
        }

        val now = System.currentTimeMillis()
        val isSnoozed = snoozeUntilMillis > now
        val allZones = repository.getAllZones()

        scheduler.scheduleNextBoundaryCheck(allZones)

        val activeZones = if (isAutomationPaused || isSnoozed) {
            emptyList()
        } else {
            allZones.filter { it.isEnabled && it.isCurrentlyInside && it.isActiveAt() }
        }

        val winningZone = activeZones.maxByOrNull { dndSeverity(it.dndLevelEnum()) }

        // Deactivate all non-winning rules first using each rule's actual conditionId
        for (zone in allZones) {
            if (winningZone?.id == zone.id) continue
            val ruleId = zone.zenRuleId ?: continue
            setRuleStateSafely(
                ruleId = ruleId,
                fallbackConditionId = zoneConditionUri(zone.id),
                summary = "Outside or inactive: ${zone.name}",
                state = Condition.STATE_FALSE
            )
        }

        if (winningZone == null) {
            val activatedDirectly = preferencesRepository.isDndActivatedDirectly()
            if (activatedDirectly || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                runCatching {
                    notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                }.onFailure { exc ->
                    Log.w(TAG, "Failed to restore normal interruption filter: ${exc.message}")
                    return DndReconcileResult.Error(
                        exc.localizedMessage ?: "Could not turn off Do Not Disturb"
                    )
                }
                if (activatedDirectly) {
                    preferencesRepository.setDndActivatedDirectly(false)
                }
            }
            restoreAudioProfileIfNeeded()
            QuietZoneTileService.requestUpdate(context)
            return if (isSnoozed) {
                DndReconcileResult.Snoozed(snoozeUntilMillis)
            } else {
                DndReconcileResult.Inactive
            }
        }

        // Winning zone should be active
        val targetFilter = interruptionFilterFor(winningZone.dndLevelEnum())
        var ruleStateSucceeded = false
        var lastError: String? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ruleId = ensureRuleForZone(winningZone)
            if (!ruleId.isNullOrBlank()) {
                val existing = runCatching {
                    notificationManager.getAutomaticZenRule(ruleId)
                }.getOrNull()
                val isRuleEnabled = existing?.isEnabled == true
                if (isRuleEnabled) {
                    val result = setRuleStateSafely(
                        ruleId = ruleId,
                        fallbackConditionId = existing?.conditionId ?: zoneConditionUri(winningZone.id),
                        summary = "Inside ${winningZone.name} (${winningZone.dndLevelEnum().shortLabel})",
                        state = Condition.STATE_TRUE
                    )
                    ruleStateSucceeded = result.isSuccess
                    if (result.isFailure) {
                        lastError = result.exceptionOrNull()?.localizedMessage
                    }
                } else {
                    lastError = "Automatic rule is disabled or unavailable in system settings"
                }
            } else {
                lastError = "Could not register automatic DND rule"
            }

            if (ruleStateSucceeded) {
                // Allow NotificationManagerService a brief moment to apply the rule state
                delay(RULE_APPLY_VERIFY_DELAY_MS)
            }
        }

        val dndActuallyOn = notificationManager.currentInterruptionFilter !=
            NotificationManager.INTERRUPTION_FILTER_ALL

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !ruleStateSucceeded || !dndActuallyOn) {
            val fallbackResult = runCatching {
                notificationManager.setInterruptionFilter(targetFilter)
            }
            if (fallbackResult.isSuccess) {
                preferencesRepository.setDndActivatedDirectly(true)
                applyAudioProfileForZone(winningZone)
                QuietZoneTileService.requestUpdate(context)
                return DndReconcileResult.Active(winningZone, usedDirectFallback = true)
            } else {
                val message = fallbackResult.exceptionOrNull()?.localizedMessage
                    ?: lastError
                    ?: "Android rejected Do Not Disturb activation"
                Log.w(TAG, "Direct DND fallback failed for ${winningZone.name}: $message")
                QuietZoneTileService.requestUpdate(context)
                return DndReconcileResult.Error(message)
            }
        }

        applyAudioProfileForZone(winningZone)
        QuietZoneTileService.requestUpdate(context)
        return DndReconcileResult.Active(winningZone, usedDirectFallback = false)
    }

    private suspend fun applyAudioProfileForZone(zone: QuietZoneEntity) {
        // Media volume mute/restore
        if (zone.muteMediaVolume) {
            val currentMedia = runCatching {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }.getOrDefault(0)
            val savedMedia = preferencesRepository.savedMediaVolume()
            if (savedMedia < 0) {
                preferencesRepository.setSavedMediaVolume(currentMedia)
            }
            if (currentMedia > 0) {
                runCatching {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                }.onFailure { exc ->
                    Log.w(TAG, "Failed to mute media volume: ${exc.message}")
                }
            }
        } else {
            restoreSavedMediaVolume()
        }

        // Vibrate preference (only for Priority Only so Alarms/Total Silence remain strict)
        if (zone.vibrateMode && zone.dndLevelEnum() == DndLevel.PRIORITY_ONLY) {
            val currentRinger = runCatching { audioManager.ringerMode }.getOrDefault(AudioManager.RINGER_MODE_NORMAL)
            val savedRinger = preferencesRepository.savedRingerMode()
            if (savedRinger < 0) {
                preferencesRepository.setSavedRingerMode(currentRinger)
            }
            if (currentRinger != AudioManager.RINGER_MODE_VIBRATE) {
                runCatching {
                    audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                }.onFailure { exc ->
                    Log.w(TAG, "Failed to set vibrate ringer mode: ${exc.message}")
                }
            }
        } else {
            restoreSavedRingerMode()
        }
    }

    private suspend fun restoreAudioProfileIfNeeded() {
        restoreSavedMediaVolume()
        restoreSavedRingerMode()
    }

    private suspend fun restoreSavedMediaVolume() {
        val savedMedia = preferencesRepository.savedMediaVolume()
        if (savedMedia >= 0) {
            val maxVol = runCatching {
                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            }.getOrDefault(savedMedia)
            runCatching {
                audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    savedMedia.coerceIn(0, maxVol),
                    0
                )
            }.onFailure { exc ->
                Log.w(TAG, "Failed to restore media volume: ${exc.message}")
            }
            preferencesRepository.setSavedMediaVolume(-1)
        }
    }

    private suspend fun restoreSavedRingerMode() {
        val savedRinger = preferencesRepository.savedRingerMode()
        if (savedRinger >= 0) {
            runCatching {
                audioManager.ringerMode = savedRinger
            }.onFailure { exc ->
                Log.w(TAG, "Failed to restore ringer mode: ${exc.message}")
            }
            preferencesRepository.setSavedRingerMode(-1)
        }
    }

    suspend fun diagnosticsSnapshot(): DndDiagnosticsSnapshot {
        val granted = hasPolicyAccess()
        val currentLabel = currentInterruptionFilterLabel()
        val zones = repository.getAllZones()
        var registered = 0
        var enabled = 0
        if (granted) {
            for (zone in zones) {
                val ruleId = zone.zenRuleId ?: continue
                val rule = runCatching { notificationManager.getAutomaticZenRule(ruleId) }.getOrNull()
                if (rule != null) {
                    registered++
                    if (rule.isEnabled) enabled++
                }
            }
        }
        val directActive = preferencesRepository.isDndActivatedDirectly()
        return DndDiagnosticsSnapshot(
            policyAccessGranted = granted,
            currentFilterLabel = currentLabel,
            registeredRulesCount = registered,
            enabledRulesCount = enabled,
            activatedDirectly = directActive
        )
    }

    suspend fun runSelfTest(): Pair<Boolean, String> {
        if (!hasPolicyAccess()) {
            return false to "Grant Do Not Disturb access first."
        }
        val originalFilter = runCatching { notificationManager.currentInterruptionFilter }
            .getOrDefault(NotificationManager.INTERRUPTION_FILTER_ALL)
        return try {
            val target = if (originalFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }
            notificationManager.setInterruptionFilter(target)
            delay(280L)
            val observed = notificationManager.currentInterruptionFilter
            val toggled = if (originalFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
                observed != NotificationManager.INTERRUPTION_FILTER_ALL
            } else {
                observed == NotificationManager.INTERRUPTION_FILTER_ALL
            }
            // Restore original state cleanly
            runCatching { notificationManager.setInterruptionFilter(originalFilter) }
            delay(150L)

            if (toggled) {
                true to "DND toggled and restored successfully."
            } else {
                false to "Android did not change DND state. Check system DND & battery restrictions."
            }
        } catch (exc: SecurityException) {
            false to "Permission denied: ${exc.localizedMessage ?: "re-grant DND access"}"
        } catch (exc: Exception) {
            runCatching { notificationManager.setInterruptionFilter(originalFilter) }
            false to "Self-test failed: ${exc.localizedMessage ?: "unknown error"}"
        }
    }

    private fun currentInterruptionFilterLabel(): String = when (
        runCatching { notificationManager.currentInterruptionFilter }
            .getOrDefault(NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
    ) {
        NotificationManager.INTERRUPTION_FILTER_ALL -> "Off (Normal)"
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "On (Priority)"
        NotificationManager.INTERRUPTION_FILTER_ALARMS -> "On (Alarms only)"
        NotificationManager.INTERRUPTION_FILTER_NONE -> "On (Total silence)"
        else -> "Unknown"
    }

    private fun setRuleStateSafely(
        ruleId: String,
        fallbackConditionId: Uri,
        summary: String,
        state: Int
    ): Result<Unit> {
        return runCatching {
            val existing = notificationManager.getAutomaticZenRule(ruleId) ?: return Result.failure(
                IllegalStateException("Rule $ruleId not found")
            )
            val conditionId = existing.conditionId ?: fallbackConditionId
            notificationManager.setAutomaticZenRuleState(
                ruleId,
                Condition(conditionId, summary, state)
            )
        }.onFailure { exc ->
            Log.w(TAG, "setAutomaticZenRuleState failed for $ruleId: ${exc.message}")
        }
    }

    private fun buildRule(zone: QuietZoneEntity): AutomaticZenRule {
        val level = zone.dndLevelEnum()
        val conditionUri = zoneConditionUri(zone.id)
        val interruptionFilter = interruptionFilterFor(level)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            AutomaticZenRule.Builder("QuietZone: ${zone.name}", conditionUri)
                .setType(AutomaticZenRule.TYPE_OTHER)
                .setInterruptionFilter(interruptionFilter)
                .setZenPolicy(buildZenPolicy(level))
                .setConfigurationActivity(configComponent)
                .setIconResId(R.drawable.ic_quietzone_zen)
                .setEnabled(zone.isEnabled)
                .setConditionId(conditionUri)
                .setTriggerDescription("Automatically enables ${level.title} inside ${zone.name}")
                .build()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            AutomaticZenRule(
                "QuietZone: ${zone.name}",
                null,
                configComponent,
                conditionUri,
                buildZenPolicy(level),
                interruptionFilter,
                zone.isEnabled
            )
        } else {
            @Suppress("DEPRECATION")
            AutomaticZenRule(
                "QuietZone: ${zone.name}",
                configComponent,
                conditionUri,
                interruptionFilter,
                zone.isEnabled
            )
        }
    }

    private fun buildZenPolicy(level: DndLevel): ZenPolicy {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val builder = ZenPolicy.Builder()
            when (level) {
                DndLevel.PRIORITY_ONLY -> builder
                    .allowAlarms(true)
                    .allowMedia(true)
                    .allowSystem(false)
                    .allowReminders(true)
                    .allowEvents(true)
                    .allowCalls(ZenPolicy.PEOPLE_TYPE_STARRED)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_STARRED)
                    .allowRepeatCallers(true)
                DndLevel.ALARMS_ONLY -> builder
                    .allowAlarms(true)
                    .allowMedia(false)
                    .allowSystem(false)
                    .allowReminders(false)
                    .allowEvents(false)
                    .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowRepeatCallers(false)
                DndLevel.TOTAL_SILENCE -> builder
                    .allowAlarms(false)
                    .allowMedia(false)
                    .allowSystem(false)
                    .allowReminders(false)
                    .allowEvents(false)
                    .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
                    .allowRepeatCallers(false)
            }.build()
        } else {
            throw IllegalStateException("ZenPolicy requires API 29+")
        }
    }

    private fun interruptionFilterFor(level: DndLevel): Int = when (level) {
        DndLevel.PRIORITY_ONLY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        DndLevel.ALARMS_ONLY -> NotificationManager.INTERRUPTION_FILTER_ALARMS
        DndLevel.TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
    }

    private fun zoneConditionUri(zoneId: Long): Uri =
        Uri.parse("quietzone://zone/$zoneId")

    private fun dndSeverity(level: DndLevel): Int = when (level) {
        DndLevel.PRIORITY_ONLY -> 1
        DndLevel.ALARMS_ONLY -> 2
        DndLevel.TOTAL_SILENCE -> 3
    }

    companion object {
        private const val TAG = "DndController"
        private const val RULE_APPLY_VERIFY_DELAY_MS = 180L
    }
}

sealed interface DndReconcileResult {
    data class Active(val zone: QuietZoneEntity, val usedDirectFallback: Boolean = false) : DndReconcileResult
    data class Snoozed(val untilMillis: Long) : DndReconcileResult
    data object Inactive : DndReconcileResult
    data object MissingPermission : DndReconcileResult
    data class Error(val message: String) : DndReconcileResult
}
