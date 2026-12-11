package it.monitor.fv;

import android.content.Context;
import android.content.SharedPreferences;

public class InverterConfig {
    private static final String PREFS_NAME = "monitor_fv_prefs";
    public static final int LUX_PORT = 8000;
    public static final int DEYE_PORT = 8899;

    public String lux1Ip, lux1DongleSn, lux1InvSn;
    public String lux2Ip, lux2DongleSn, lux2InvSn;
    public String deye1Ip, deye2Ip;
    public long deye1LoggerSn, deye2LoggerSn;
    public boolean lux1Enabled, lux2Enabled, deye1Enabled, deye2Enabled;
    public int lowSocThreshold, nightStartHour, nightEndHour;
    public double batteryCapacityKwh;
    public boolean quietNightAlarms;

    public static InverterConfig load(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        InverterConfig c = new InverterConfig();
        c.lux1Ip = p.getString("lux1_ip", "192.168.1.101");
        c.lux1DongleSn = p.getString("lux1_dongle", "BA12345678");
        c.lux1InvSn = p.getString("lux1_inv", "1234567890");
        c.lux2Ip = p.getString("lux2_ip", "192.168.1.102");
        c.lux2DongleSn = p.getString("lux2_dongle", "BA87654321");
        c.lux2InvSn = p.getString("lux2_inv", "0987654321");
        c.deye1Ip = p.getString("deye1_ip", "192.168.1.103");
        c.deye1LoggerSn = p.getLong("deye1_sn", 2712345678L);
        c.deye2Ip = p.getString("deye2_ip", "192.168.1.104");
        c.deye2LoggerSn = p.getLong("deye2_sn", 2787654321L);
        c.lux1Enabled = p.getBoolean("lux1_enabled", true);
        c.lux2Enabled = p.getBoolean("lux2_enabled", true);
        c.deye1Enabled = p.getBoolean("deye1_enabled", true);
        c.deye2Enabled = p.getBoolean("deye2_enabled", true);
        c.lowSocThreshold = p.getInt("low_soc_threshold", 20);
        c.nightStartHour = p.getInt("night_start_hour", 22);
        c.nightEndHour = p.getInt("night_end_hour", 7);
        c.batteryCapacityKwh = p.getFloat("battery_capacity_kwh", 0f);
        c.quietNightAlarms = p.getBoolean("quiet_night_alarms", false);
        return c;
    }

    public void save(Context ctx) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        e.putString("lux1_ip", lux1Ip.trim());
        e.putString("lux1_dongle", lux1DongleSn.trim());
        e.putString("lux1_inv", lux1InvSn.trim());
        e.putString("lux2_ip", lux2Ip.trim());
        e.putString("lux2_dongle", lux2DongleSn.trim());
        e.putString("lux2_inv", lux2InvSn.trim());
        e.putString("deye1_ip", deye1Ip.trim());
        e.putLong("deye1_sn", deye1LoggerSn);
        e.putString("deye2_ip", deye2Ip.trim());
        e.putLong("deye2_sn", deye2LoggerSn);
        e.putBoolean("lux1_enabled", lux1Enabled);
        e.putBoolean("lux2_enabled", lux2Enabled);
        e.putBoolean("deye1_enabled", deye1Enabled);
        e.putBoolean("deye2_enabled", deye2Enabled);
        e.putInt("low_soc_threshold", lowSocThreshold);
        e.putInt("night_start_hour", nightStartHour);
        e.putInt("night_end_hour", nightEndHour);
        e.putFloat("battery_capacity_kwh", (float) Math.max(0.0, batteryCapacityKwh));
        e.putBoolean("quiet_night_alarms", quietNightAlarms);
        e.apply();
    }
}
