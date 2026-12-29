package com.example.system

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import com.example.R
import com.example.data.DndLevel
import com.example.data.QuietZoneEntity
import com.example.data.QuietZoneRepository

class DndController(
    private val context: Context,
    private val repository: QuietZoneRepository,
    private val scheduler: AutomationScheduler
) {
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val configComponent: ComponentName
        get() = ComponentName(context, ZenRuleConfigActivity::class.java)

    fun hasPolicyAccess(): Boolean = notificationManager.isNotificationPolicyAccessGranted

    suspend fun ensureRuleForZone(zone: QuietZoneEntity): String? {
        if (!hasPolicyAccess() || zone.id == 0L) return zone.zenRuleId

        val existingRuleId = zone.zenRuleId
        if (!existingRuleId.isNullOrBlank()) {
            val existing = runCatching { notificationManager.getAutomaticZenRule(existingRuleId) }.getOrNull()
            if (existing != null) {
                runCatching {
                    val updated = buildRule(zone)
                    notificationManager.updateAutomaticZenRule(existingRuleId, updated)
                }
                return existingRuleId
            }
        }

        val createdId = runCatching {
            notificationManager.addAutomaticZenRule(buildRule(zone))
        }.getOrNull()

        if (!createdId.isNullOrBlank()) {
            repository.updateZenRuleId(zone.id, createdId)
        }
        return createdId
    }

    fun removeRule(ruleId: String?) {
        if (ruleId.isNullOrBlank() || !hasPolicyAccess()) return
        runCatching {
            notificationManager.setAutomaticZenRuleState(
                ruleId,
                Condition(ruleConditionUri(ruleId), "QuietZone removed", Condition.STATE_FALSE)
            )
            notificationManager.removeAutomaticZenRule(ruleId)
        }
    }

    /**
     * Reconciles all saved zones against Android DND state, honoring global pause,
     * quick snooze expiration, and per-zone active day/time schedules.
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

        for (zone in allZones) {
            val shouldBeActive = winningZone?.id == zone.id
            val ruleId = if (shouldBeActive) ensureRuleForZone(zone) else zone.zenRuleId
            if (!ruleId.isNullOrBlank()) {
                runCatching {
                    val state = if (shouldBeActive) Condition.STATE_TRUE else Condition.STATE_FALSE
                    val summary = if (shouldBeActive) {
                        "Inside ${zone.name} (${zone.dndLevelEnum().shortLabel})"
                    } else {
                        "Outside or inactive: ${zone.name}"
                    }
                    notificationManager.setAutomaticZenRuleState(
                        ruleId,
                        Condition(ruleConditionUri(ruleId), summary, state)
                    )
                }
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            runCatching {
                val filter = when (winningZone?.dndLevelEnum()) {
                    DndLevel.PRIORITY_ONLY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    DndLevel.ALARMS_ONLY -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                    DndLevel.TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
                    null -> NotificationManager.INTERRUPTION_FILTER_ALL
                }
                notificationManager.setInterruptionFilter(filter)
            }
        }

        return when {
            winningZone != null -> DndReconcileResult.Active(winningZone)
            isSnoozed -> DndReconcileResult.Snoozed(snoozeUntilMillis)
            else -> DndReconcileResult.Inactive
        }
    }

    private fun buildRule(zone: QuietZoneEntity): AutomaticZenRule {
        val level = zone.dndLevelEnum()
        val conditionUri = Uri.parse("quietzone://zone/${zone.id}")
        val interruptionFilter = when (level) {
            DndLevel.PRIORITY_ONLY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            DndLevel.ALARMS_ONLY -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            DndLevel.TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            AutomaticZenRule.Builder("QuietZone: ${zone.name}", conditionUri)
                .setInterruptionFilter(interruptionFilter)
                .setZenPolicy(buildZenPolicy(level))
                .setConfigurationActivity(configComponent)
                .setIconResId(R.drawable.ic_launcher_foreground)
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

    private fun ruleConditionUri(ruleId: String): Uri =
        Uri.parse("quietzone://rule/$ruleId")

    private fun dndSeverity(level: DndLevel): Int = when (level) {
        DndLevel.PRIORITY_ONLY -> 1
        DndLevel.ALARMS_ONLY -> 2
        DndLevel.TOTAL_SILENCE -> 3
    }
}

sealed interface DndReconcileResult {
    data class Active(val zone: QuietZoneEntity) : DndReconcileResult
    data class Snoozed(val untilMillis: Long) : DndReconcileResult
    data object Inactive : DndReconcileResult
    data object MissingPermission : DndReconcileResult
}
