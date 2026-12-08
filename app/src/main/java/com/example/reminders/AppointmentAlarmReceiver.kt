package com.example.reminders

import com.example.data.occupiesSlot
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.AppDatabase
import com.example.data.Appointment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AppointmentAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("appointment_id", -1L)
        if (id <= 0L) return
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appointment = AppDatabase.getDatabase(app).appointmentDao().getById(id) ?: return@launch
                if (!appointment.canScheduleReminder() || appointment.date <= System.currentTimeMillis()) return@launch
                val expectedDate = intent.getLongExtra("appointment_time", appointment.date)
                if (expectedDate != appointment.date) return@launch
                val formatted = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(appointment.date))
                showAppointmentReminder(app, appointment, formatted)
            } catch (e: Exception) {
                Log.e("AppointmentAlarm", "Could not display appointment reminder", e)
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        fun reschedule(context: Context, appointment: Appointment) {
            cancelReminder(context, appointment.id)
            val now = System.currentTimeMillis()
            if (!appointment.canScheduleReminder() || appointment.date <= now) return
            if (appointment.date <= now + 60 * 60_000L) {
                val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(appointment.date))
                showAppointmentReminder(context, appointment, time)
            } else {
                scheduleExactReminder(context, appointment.id, appointment.patientName, appointment.date)
            }
        }

        fun scheduleExactReminder(
            context: Context,
            appointmentId: Long,
            patientName: String,
            appointmentTimeMillis: Long,
            leadMinutes: Int = 60
        ) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerTime = appointmentTimeMillis - (leadMinutes * 60 * 1000L)
            if (triggerTime <= System.currentTimeMillis()) return

            val intent = Intent(context, AppointmentAlarmReceiver::class.java).apply {
                putExtra("appointment_id", appointmentId)
                putExtra("appointment_time", appointmentTimeMillis)
                putExtra("patient_name", patientName)
                putExtra("time_text", "$leadMinutes دقیقه دیگر")
            }

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                appointmentId.toInt(),
                intent,
                flags
            )

            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
        }

        fun cancelReminder(context: Context, appointmentId: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, AppointmentAlarmReceiver::class.java)
            val flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                appointmentId.toInt(),
                intent,
                flags
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }
}

internal fun Appointment.canScheduleReminder(): Boolean =
    occupiesSlot()
