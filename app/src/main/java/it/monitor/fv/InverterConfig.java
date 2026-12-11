package it.monitor.fv;

import android.content.Context;
import android.content.SharedPreferences;

public class InverterConfig {
    private static final String PREFS_NAME = "monitor_fv_prefs";
    public static final int LUX_PORT = 8000;
    public static final int DEYE_PORT = 8899;

    public static final String DEF_LUX1_IP = "192.168.1.43";
    public static final String DEF_LUX1_DONGLE = "DG43901870";
    public static final String DEF_LUX1_INV = "4403801042";

    public static final String DEF_LUX2_IP = "192.168.1.144";
    public static final String DEF_LUX2_DONGLE = "DG61703048";
    public static final String DEF_LUX2_INV = "62030V0935";

    public static final String DEF_DEYE1_IP = "192.168.1.175";
    public static final long DEF_DEYE1_SN = 1289680678L;

    public static final String DEF_DEYE2_IP = "192.168.1.176";
    public static final long DEF_DEYE2_SN = 1288840744L;

    public static final int DEF_LOW_SOC = 20;
    public static final int DEF_NIGHT_START = 22;
    public static final int DEF_NIGHT_END = 7;
    public static final float DEF_BATT_KWH = 16.0f;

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
        c.lux1Ip = p.getString("lux1_ip", DEF_LUX1_IP);
        c.lux1DongleSn = p.getString("lux1_dongle", DEF_LUX1_DONGLE);
        c.lux1InvSn = p.getString("lux1_inv", DEF_LUX1_INV);
        c.lux2Ip = p.getString("lux2_ip", DEF_LUX2_IP);
        c.lux2DongleSn = p.getString("lux2_dongle", DEF_LUX2_DONGLE);
        c.lux2InvSn = p.getString("lux2_inv", DEF_LUX2_INV);
        c.deye1Ip = p.getString("deye1_ip", DEF_DEYE1_IP);
        c.deye1LoggerSn = p.getLong("deye1_sn", DEF_DEYE1_SN);
        c.deye2Ip = p.getString("deye2_ip", DEF_DEYE2_IP);
        c.deye2LoggerSn = p.getLong("deye2_sn", DEF_DEYE2_SN);
        c.lux1Enabled = p.getBoolean("lux1_enabled", true);
        c.lux2Enabled = p.getBoolean("lux2_enabled", true);
        c.deye1Enabled = p.getBoolean("deye1_enabled", true);
        c.deye2Enabled = p.getBoolean("deye2_enabled", true);
        c.lowSocThreshold = p.getInt("low_soc_threshold", DEF_LOW_SOC);
        c.nightStartHour = p.getInt("night_start_hour", DEF_NIGHT_START);
        c.nightEndHour = p.getInt("night_end_hour", DEF_NIGHT_END);
        c.batteryCapacityKwh = p.getFloat("battery_capacity_kwh", DEF_BATT_KWH);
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