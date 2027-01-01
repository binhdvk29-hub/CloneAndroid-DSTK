package com.volam.cloneandroid.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

enum class SleepWakePauseStatus {
    SUPPRESSED,
    NEEDS_PERMISSION,
    FAILED
}

/**
 * Tạm thời chặn thông báo làm sáng màn hình (qua NotificationManager DND Policy)
 * khi bật chế độ Treo máy OLED, và khôi phục trạng thái DND gốc ngay khi mở khóa.
 */
class SleepWakeController(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val notificationManager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun hasDndPolicyAccess(): Boolean {
        val nm = notificationManager ?: return false
        return runCatching { nm.isNotificationPolicyAccessGranted }.getOrDefault(false)
    }

    fun isNotificationWakeSuppressed(): Boolean {
        return prefs.getBoolean(KEY_ACTIVE, false) && hasDndPolicyAccess()
    }

    fun pauseAutoScreenWake(): SleepWakePauseStatus {
        val nm = notificationManager ?: return SleepWakePauseStatus.FAILED
        if (!hasDndPolicyAccess()) return SleepWakePauseStatus.NEEDS_PERMISSION

        return try {
            val prevFilter = nm.currentInterruptionFilter
            val prevPolicy = nm.notificationPolicy

            if (!prefs.getBoolean(KEY_ACTIVE, false)) {
                val convSenders = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    prevPolicy?.priorityConversationSenders
                        ?: NotificationManager.Policy.CONVERSATION_SENDERS_ANYONE
                } else {
                    0
                }
                prefs.edit()
                    .putBoolean(KEY_ACTIVE, true)
                    .putInt(KEY_FILTER, prevFilter)
                    .putInt(KEY_CATEGORIES, prevPolicy?.priorityCategories ?: 0)
                    .putInt(KEY_CALL_SENDERS, prevPolicy?.priorityCallSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_ANY)
                    .putInt(KEY_MSG_SENDERS, prevPolicy?.priorityMessageSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_ANY)
                    .putInt(KEY_VISUAL_EFFECTS, prevPolicy?.suppressedVisualEffects ?: 0)
                    .putInt(KEY_CONV_SENDERS, convSenders)
                    .apply()
            }

            val existingEffects = prevPolicy?.suppressedVisualEffects ?: 0
            val suppressedEffects = buildWakeSuppressVisualEffects(existingEffects, Build.VERSION.SDK_INT)

            val targetPolicy = createPolicy(
                priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
                priorityCallSenders = prevPolicy?.priorityCallSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                priorityMessageSenders = prevPolicy?.priorityMessageSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                suppressedVisualEffects = suppressedEffects,
                priorityConversationSenders = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    NotificationManager.Policy.CONVERSATION_SENDERS_NONE
                } else {
                    0
                }
            )
            nm.notificationPolicy = targetPolicy

            val targetFilter = if (prevFilter == NotificationManager.INTERRUPTION_FILTER_NONE) {
                NotificationManager.INTERRUPTION_FILTER_NONE
            } else {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            }
            nm.setInterruptionFilter(targetFilter)

            SleepWakePauseStatus.SUPPRESSED
        } catch (_: SecurityException) {
            SleepWakePauseStatus.NEEDS_PERMISSION
        } catch (_: Throwable) {
            SleepWakePauseStatus.FAILED
        }
    }

    fun restoreAutoScreenWake(): Boolean {
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return false
        val hasSnapshot = prefs.contains(KEY_FILTER)
        val filter = prefs.getInt(KEY_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
        val cats = prefs.getInt(KEY_CATEGORIES, 0)
        val calls = prefs.getInt(KEY_CALL_SENDERS, NotificationManager.Policy.PRIORITY_SENDERS_ANY)
        val msgs = prefs.getInt(KEY_MSG_SENDERS, NotificationManager.Policy.PRIORITY_SENDERS_ANY)
        val effects = prefs.getInt(KEY_VISUAL_EFFECTS, 0)
        val convs = prefs.getInt(KEY_CONV_SENDERS, 0)

        prefs.edit().clear().apply()

        val nm = notificationManager ?: return false
        if (!hasSnapshot || !hasDndPolicyAccess()) return false

        return try {
            nm.notificationPolicy = createPolicy(cats, calls, msgs, effects, convs)
            nm.setInterruptionFilter(filter)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun restoreIfOrphaned(): Boolean = restoreAutoScreenWake()

    companion object {
        private const val PREFS_NAME = "clone_sleep_wake_prefs"
        private const val KEY_ACTIVE = "dnd_active"
        private const val KEY_FILTER = "interruption_filter"
        private const val KEY_CATEGORIES = "priority_categories"
        private const val KEY_CALL_SENDERS = "call_senders"
        private const val KEY_MSG_SENDERS = "msg_senders"
        private const val KEY_VISUAL_EFFECTS = "visual_effects"
        private const val KEY_CONV_SENDERS = "conv_senders"

        fun buildWakeSuppressVisualEffects(
            existingEffects: Int,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Int {
            val wakeEffects = if (sdkInt >= Build.VERSION_CODES.P) {
                NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT
            } else {
                @Suppress("DEPRECATION")
                (NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF)
            }
            return existingEffects or wakeEffects
        }

        fun createPolicy(
            priorityCategories: Int,
            priorityCallSenders: Int,
            priorityMessageSenders: Int,
            suppressedVisualEffects: Int,
            priorityConversationSenders: Int
        ): NotificationManager.Policy {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                NotificationManager.Policy(
                    priorityCategories,
                    priorityCallSenders,
                    priorityMessageSenders,
                    suppressedVisualEffects,
                    priorityConversationSenders
                )
            } else {
                @Suppress("DEPRECATION")
                NotificationManager.Policy(
                    priorityCategories,
                    priorityCallSenders,
                    priorityMessageSenders,
                    suppressedVisualEffects
                )
            }
        }

        fun dndPolicySettingsIntent(): Intent =
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
    }
}
