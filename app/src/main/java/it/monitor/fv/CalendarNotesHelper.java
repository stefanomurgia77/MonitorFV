package it.monitor.fv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class CalendarNotesHelper {
    private static final String PREFS_NAME = "MonitorFVCalendarNotes";
    private static final String KEY_NOTIFIED_PREFIX = "notified_";
    private static final int NOTIF_ID = 4101;

    public static String formatKey(int year, int monthZeroBased, int dayOfMonth) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth);
    }

    public static String formatMonthYearLabel(int year, int monthZeroBased) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, monthZeroBased);
        c.set(Calendar.DAY_OF_MONTH, 1);
        SimpleDateFormat sdf = new SimpleDateFormat("MMMM yyyy", Locale.ITALIAN);
        String raw = sdf.format(c.getTime());
        if (raw.length() > 1) {
            raw = raw.substring(0, 1).toUpperCase(Locale.ITALIAN) + raw.substring(1);
        }
        return raw;
    }

    public static String getHolidayLabel(int year, int monthZeroBased, int dayOfMonth) {
        int m1 = monthZeroBased + 1;
        if (m1 == 1 && dayOfMonth == 1) return "1 Gen Capodanno";
        if (m1 == 1 && dayOfMonth == 6) return "6 Gen Epifania";
        if (m1 == 4 && dayOfMonth == 25) return "25 Apr Liberazione";
        if (m1 == 5 && dayOfMonth == 1) return "1 Mag Lavoro";
        if (m1 == 6 && dayOfMonth == 2) return "2 Giu Repubblica";
        if (m1 == 8 && dayOfMonth == 15) return "15 Ago Ferragosto";
        if (m1 == 11 && dayOfMonth == 1) return "1 Nov Ognissanti";
        if (m1 == 12 && dayOfMonth == 8) return "8 Dic Immacolata";
        if (m1 == 12 && dayOfMonth == 25) return "25 Dic Natale";
        if (m1 == 12 && dayOfMonth == 26) return "26 Dic S. Stefano";
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, monthZeroBased);
        c.set(Calendar.DAY_OF_MONTH, dayOfMonth);
        if (c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) {
            return dayOfMonth + " Domenica";
        }
        return "";
    }

    public static String getMonthHolidaysSummary(int year, int monthZeroBased) {
        StringBuilder sb = new StringBuilder();
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, monthZeroBased);
        int maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH);
        for (int d = 1; d <= maxDay; d++) {
            String lbl = getHolidayLabel(year, monthZeroBased, d);
            if (lbl.length() > 0 && lbl.indexOf("Domenica") < 0) {
                if (sb.length() > 0) sb.append(" • ");
                sb.append(lbl);
            }
        }
        if (sb.length() == 0) {
            return "Festivi mese: Domeniche";
        }
        return "Festivi: " + sb.toString();
    }

    public static String getTodayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static String getTomorrowKey() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, 1);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
    }

    public static String getNote(Context ctx, String dateKey) {
        if (ctx == null || dateKey == null) return "";
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString("note_" + dateKey, "");
    }

    public static void saveNote(Context ctx, String dateKey, String note) {
        if (ctx == null || dateKey == null) return;
        String clean = (note == null) ? "" : note.trim();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor ed = prefs.edit();
        if (clean.length() == 0) {
            ed.remove("note_" + dateKey);
            ed.remove(KEY_NOTIFIED_PREFIX + dateKey);
        } else {
            ed.putString("note_" + dateKey, clean);
            ed.putBoolean(KEY_NOTIFIED_PREFIX + dateKey, false);
        }
        ed.apply();
    }

    public static String getUpcomingAlertMessage(Context ctx) {
        if (ctx == null) return null;
        String todayKey = getTodayKey();
        String todayNote = getNote(ctx, todayKey);
        if (todayNote.length() > 0) {
            return "Evento oggi (" + todayKey + "): " + todayNote;
        }
        String tomKey = getTomorrowKey();
        String tomNote = getNote(ctx, tomKey);
        if (tomNote.length() > 0) {
            return "In previsione domani (" + tomKey + "): " + tomNote;
        }
        return null;
    }

    public static void notifyIfDue(Context ctx, String dateKey, String title, String message) {
        if (ctx == null || dateKey == null || message == null || message.length() == 0) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_NOTIFIED_PREFIX + dateKey, false)) return;

        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                Intent openIntent = new Intent(ctx, MainActivity.class);
                openIntent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                int piFlags = (Build.VERSION.SDK_INT >= 23) ? PendingIntent.FLAG_IMMUTABLE : 0;
                PendingIntent pi = PendingIntent.getActivity(ctx, 0, openIntent, piFlags);

                Notification.Builder b;
                if (Build.VERSION.SDK_INT >= 26) {
                    String chId = "monitor_fv_events";
                    NotificationChannel ch = new NotificationChannel(chId, "Eventi Calendario", NotificationManager.IMPORTANCE_DEFAULT);
                    nm.createNotificationChannel(ch);
                    b = new Notification.Builder(ctx, chId);
                } else {
                    b = new Notification.Builder(ctx);
                }
                b.setSmallIcon(R.drawable.solarmaster_pro_logo)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setContentIntent(pi)
                    .setAutoCancel(true);

                Notification n = (Build.VERSION.SDK_INT >= 16) ? b.build() : b.getNotification();
                nm.notify(NOTIF_ID, n);
            }
            prefs.edit().putBoolean(KEY_NOTIFIED_PREFIX + dateKey, true).apply();
        } catch (Exception ignored) {
        }
    }
}