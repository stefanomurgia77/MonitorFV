package it.monitor.fv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private CheckBox cbLux1Enabled, cbLux2Enabled, cbDeye1Enabled, cbDeye2Enabled, cbQuietNightAlarms;
    private EditText etLux1Ip, etLux1Dongle, etLux1Inv, etLux2Ip, etLux2Dongle, etLux2Inv;
    private EditText etDeye1Ip, etDeye1Sn, etDeye2Ip, etDeye2Sn, etLowSoc, etBattKwh, etNightStart, etNightEnd;
    private Button btnTest, btnResetDefaults;
    private TextView txtTestResult;
    private final Handler uiHandler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        cbLux1Enabled = (CheckBox) findViewById(R.id.cbLux1Enabled);
        cbLux2Enabled = (CheckBox) findViewById(R.id.cbLux2Enabled);
        cbDeye1Enabled = (CheckBox) findViewById(R.id.cbDeye1Enabled);
        cbDeye2Enabled = (CheckBox) findViewById(R.id.cbDeye2Enabled);
        cbQuietNightAlarms = (CheckBox) findViewById(R.id.cbQuietNightAlarms);

        etLux1Ip = (EditText) findViewById(R.id.etLux1Ip);
        etLux1Dongle = (EditText) findViewById(R.id.etLux1Dongle);
        etLux1Inv = (EditText) findViewById(R.id.etLux1Inv);
        etLux2Ip = (EditText) findViewById(R.id.etLux2Ip);
        etLux2Dongle = (EditText) findViewById(R.id.etLux2Dongle);
        etLux2Inv = (EditText) findViewById(R.id.etLux2Inv);
        etDeye1Ip = (EditText) findViewById(R.id.etDeye1Ip);
        etDeye1Sn = (EditText) findViewById(R.id.etDeye1Sn);
        etDeye2Ip = (EditText) findViewById(R.id.etDeye2Ip);
        etDeye2Sn = (EditText) findViewById(R.id.etDeye2Sn);
        etLowSoc = (EditText) findViewById(R.id.etLowSoc);
        etBattKwh = (EditText) findViewById(R.id.etBattKwh);
        etNightStart = (EditText) findViewById(R.id.etNightStart);
        etNightEnd = (EditText) findViewById(R.id.etNightEnd);
        btnTest = (Button) findViewById(R.id.btnTest);
        btnResetDefaults = (Button) findViewById(R.id.btnResetDefaults);
        txtTestResult = (TextView) findViewById(R.id.txtTestResult);

        populateFields(InverterConfig.load(this));

        btnTest.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { runConnectionTest(); } });
        btnResetDefaults.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { confirmResetDefaults(); } });
        ((Button) findViewById(R.id.btnCancel)).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        ((Button) findViewById(R.id.btnSave)).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveSettings(); } });
    }

    private void populateFields(InverterConfig cfg) {
        cbLux1Enabled.setChecked(cfg.lux1Enabled);
        cbLux2Enabled.setChecked(cfg.lux2Enabled);
        cbDeye1Enabled.setChecked(cfg.deye1Enabled);
        cbDeye2Enabled.setChecked(cfg.deye2Enabled);
        cbQuietNightAlarms.setChecked(cfg.quietNightAlarms);

        etLux1Ip.setText(cfg.lux1Ip); etLux1Dongle.setText(cfg.lux1DongleSn); etLux1Inv.setText(cfg.lux1InvSn);
        etLux2Ip.setText(cfg.lux2Ip); etLux2Dongle.setText(cfg.lux2DongleSn); etLux2Inv.setText(cfg.lux2InvSn);
        etDeye1Ip.setText(cfg.deye1Ip); etDeye1Sn.setText(String.valueOf(cfg.deye1LoggerSn));
        etDeye2Ip.setText(cfg.deye2Ip); etDeye2Sn.setText(String.valueOf(cfg.deye2LoggerSn));
        etLowSoc.setText(String.valueOf(cfg.lowSocThreshold));
        etBattKwh.setText(cfg.batteryCapacityKwh > 0.0 ? String.valueOf(cfg.batteryCapacityKwh) : "0");
        etNightStart.setText(String.valueOf(cfg.nightStartHour));
        etNightEnd.setText(String.valueOf(cfg.nightEndHour));
    }

    private void confirmResetDefaults() {
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Ripristina Default Impianto")
            .setMessage("Caricare i parametri predefiniti dell'impianto (Luxpower .43/.144, Deye .175/.176, SOC 20%, Batteria 16.0 kWh, Notte 22-7)?")
            .setPositiveButton("Carica Default", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    InverterConfig def = new InverterConfig();
                    def.lux1Enabled = true; def.lux2Enabled = true;
                    def.deye1Enabled = true; def.deye2Enabled = true;
                    def.lux1Ip = InverterConfig.DEF_LUX1_IP;
                    def.lux1DongleSn = InverterConfig.DEF_LUX1_DONGLE;
                    def.lux1InvSn = InverterConfig.DEF_LUX1_INV;
                    def.lux2Ip = InverterConfig.DEF_LUX2_IP;
                    def.lux2DongleSn = InverterConfig.DEF_LUX2_DONGLE;
                    def.lux2InvSn = InverterConfig.DEF_LUX2_INV;
                    def.deye1Ip = InverterConfig.DEF_DEYE1_IP;
                    def.deye1LoggerSn = InverterConfig.DEF_DEYE1_SN;
                    def.deye2Ip = InverterConfig.DEF_DEYE2_IP;
                    def.deye2LoggerSn = InverterConfig.DEF_DEYE2_SN;
                    def.lowSocThreshold = InverterConfig.DEF_LOW_SOC;
                    def.batteryCapacityKwh = InverterConfig.DEF_BATT_KWH;
                    def.nightStartHour = InverterConfig.DEF_NIGHT_START;
                    def.nightEndHour = InverterConfig.DEF_NIGHT_END;
                    def.quietNightAlarms = false;
                    populateFields(def);
                    txtTestResult.setText("Default impianto caricati nei campi. Premi 'Salva e Torna' per confermare.");
                }
            })
            .setNegativeButton("Annulla", null)
            .show();
    }

    private void runConnectionTest() {
        final boolean l1On = cbLux1Enabled.isChecked(), l2On = cbLux2Enabled.isChecked();
        final boolean d1On = cbDeye1Enabled.isChecked(), d2On = cbDeye2Enabled.isChecked();
        final String l1Ip = etLux1Ip.getText().toString().trim(), l1D = etLux1Dongle.getText().toString().trim(), l1I = etLux1Inv.getText().toString().trim();
        final String l2Ip = etLux2Ip.getText().toString().trim(), l2D = etLux2Dongle.getText().toString().trim(), l2I = etLux2Inv.getText().toString().trim();
        final String d1Ip = etDeye1Ip.getText().toString().trim(), d2Ip = etDeye2Ip.getText().toString().trim();
        final long d1Sn, d2Sn;
        try {
            d1Sn = d1On ? Long.parseLong(etDeye1Sn.getText().toString().trim()) : 0L;
            d2Sn = d2On ? Long.parseLong(etDeye2Sn.getText().toString().trim()) : 0L;
        } catch (NumberFormatException e) {
            txtTestResult.setText("Errore: inserisci seriali numerici validi per Deye #1 e #2.");
            return;
        }
        btnTest.setEnabled(false);
        txtTestResult.setText("Test in corso...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder sb = new StringBuilder();
                if (l1On) {
                    LuxpowerClient.LuxData l1 = LuxpowerClient.readInverter(l1Ip, InverterConfig.LUX_PORT, l1D, l1I);
                    sb.append("LUX #1 (").append(l1Ip).append("): ").append(l1.online ? "OK (FV " + l1.pvPowerW + "W, Carico " + l1.loadPowerW + "W, SOC " + l1.soc + "%)" : l1.errorMsg).append("\n");
                } else {
                    sb.append("LUX #1: DISABILITATO\n");
                }
                updateTestLog(sb.toString());

                if (l2On) {
                    LuxpowerClient.LuxData l2 = LuxpowerClient.readInverter(l2Ip, InverterConfig.LUX_PORT, l2D, l2I);
                    sb.append("LUX #2 (").append(l2Ip).append("): ").append(l2.online ? "OK (FV " + l2.pvPowerW + "W, Carico " + l2.loadPowerW + "W, SOC " + l2.soc + "%)" : l2.errorMsg).append("\n");
                } else {
                    sb.append("LUX #2: DISABILITATO\n");
                }
                updateTestLog(sb.toString());

                if (d1On) {
                    DeyeSolarmanClient.DeyeData d1 = DeyeSolarmanClient.readInverter(d1Ip, InverterConfig.DEYE_PORT, d1Sn);
                    sb.append("DEYE #1 (").append(d1Ip).append("): ").append(d1.online ? "OK (FV " + d1.pvPowerW + "W, RID " + d1.gridExportW + "W)" : d1.errorMsg).append("\n");
                } else {
                    sb.append("DEYE #1: DISABILITATO\n");
                }
                updateTestLog(sb.toString());

                if (d2On) {
                    DeyeSolarmanClient.DeyeData d2 = DeyeSolarmanClient.readInverter(d2Ip, InverterConfig.DEYE_PORT, d2Sn);
                    sb.append("DEYE #2 (").append(d2Ip).append("): ").append(d2.online ? "OK (FV " + d2.pvPowerW + "W, RID " + d2.gridExportW + "W)" : d2.errorMsg);
                } else {
                    sb.append("DEYE #2: DISABILITATO");
                }
                uiHandler.post(new Runnable() { @Override public void run() { txtTestResult.setText(sb.toString()); btnTest.setEnabled(true); } });
            }
        }).start();
    }

    private void updateTestLog(final String text) {
        uiHandler.post(new Runnable() { @Override public void run() { txtTestResult.setText(text + "Verifica successiva..."); } });
    }

    private void saveSettings() {
        try {
            boolean l1On = cbLux1Enabled.isChecked(), l2On = cbLux2Enabled.isChecked();
            boolean d1On = cbDeye1Enabled.isChecked(), d2On = cbDeye2Enabled.isChecked();
            String l1Ip = etLux1Ip.getText().toString().trim();
            String l1D = etLux1Dongle.getText().toString().trim();
            String l1I = etLux1Inv.getText().toString().trim();
            String l2Ip = etLux2Ip.getText().toString().trim();
            String l2D = etLux2Dongle.getText().toString().trim();
            String l2I = etLux2Inv.getText().toString().trim();
            String d1Ip = etDeye1Ip.getText().toString().trim();
            String d2Ip = etDeye2Ip.getText().toString().trim();

            if (l1On && (l1Ip.length() == 0 || l1D.length() != 10 || l1I.length() != 10)) {
                Toast.makeText(this, "Luxpower #1: verifica IP e seriali da 10 caratteri", Toast.LENGTH_LONG).show();
                return;
            }
            if (l2On && (l2Ip.length() == 0 || l2D.length() != 10 || l2I.length() != 10)) {
                Toast.makeText(this, "Luxpower #2: verifica IP e seriali da 10 caratteri", Toast.LENGTH_LONG).show();
                return;
            }
            if ((d1On && d1Ip.length() == 0) || (d2On && d2Ip.length() == 0)) {
                Toast.makeText(this, "Inserisci IP valido per i Deye abilitati", Toast.LENGTH_LONG).show();
                return;
            }

            int lowSoc = Integer.parseInt(etLowSoc.getText().toString().trim());
            int nStart = Integer.parseInt(etNightStart.getText().toString().trim());
            int nEnd = Integer.parseInt(etNightEnd.getText().toString().trim());
            String battRaw = etBattKwh.getText().toString().trim().replace(',', '.');
            double battKwh = (battRaw.length() > 0) ? Double.parseDouble(battRaw) : 0.0;

            if (lowSoc < 0 || lowSoc > 100) { Toast.makeText(this, "SOC deve essere tra 0 e 100", Toast.LENGTH_LONG).show(); return; }
            if (nStart < 0 || nStart > 23 || nEnd < 0 || nEnd > 23) { Toast.makeText(this, "Orari tra 0 e 23", Toast.LENGTH_LONG).show(); return; }
            if (battKwh < 0.0 || battKwh > 500.0) { Toast.makeText(this, "Capacita batteria non valida (0-500 kWh)", Toast.LENGTH_LONG).show(); return; }

            InverterConfig prevCfg = InverterConfig.load(this);
            InverterConfig cfg = new InverterConfig();
            cfg.lux1Enabled = l1On; cfg.lux2Enabled = l2On;
            cfg.deye1Enabled = d1On; cfg.deye2Enabled = d2On;
            cfg.lux1Ip = l1Ip; cfg.lux1DongleSn = l1D; cfg.lux1InvSn = l1I;
            cfg.lux2Ip = l2Ip; cfg.lux2DongleSn = l2D; cfg.lux2InvSn = l2I;
            cfg.deye1Ip = d1Ip;
            String d1SnStr = etDeye1Sn.getText().toString().trim();
            cfg.deye1LoggerSn = d1On ? Long.parseLong(d1SnStr) : (d1SnStr.length() > 0 ? Long.parseLong(d1SnStr) : prevCfg.deye1LoggerSn);
            cfg.deye2Ip = d2Ip;
            String d2SnStr = etDeye2Sn.getText().toString().trim();
            cfg.deye2LoggerSn = d2On ? Long.parseLong(d2SnStr) : (d2SnStr.length() > 0 ? Long.parseLong(d2SnStr) : prevCfg.deye2LoggerSn);
            cfg.lowSocThreshold = lowSoc;
            cfg.batteryCapacityKwh = battKwh;
            cfg.nightStartHour = nStart;
            cfg.nightEndHour = nEnd;
            cfg.quietNightAlarms = cbQuietNightAlarms.isChecked();
            cfg.save(this);
            Toast.makeText(this, "Impostazioni salvate", Toast.LENGTH_SHORT).show();
            finish();
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Controlla i campi numerici (seriali Deye, SOC, kWh, orari)", Toast.LENGTH_LONG).show();
        }
    }
}