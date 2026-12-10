package it.monitor.fv;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private EditText etLux1Ip, etLux1Dongle, etLux1Inv, etLux2Ip, etLux2Dongle, etLux2Inv;
    private EditText etDeye1Ip, etDeye1Sn, etDeye2Ip, etDeye2Sn, etLowSoc, etNightStart, etNightEnd;
    private Button btnTest;
    private TextView txtTestResult;
    private final Handler uiHandler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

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
        etNightStart = (EditText) findViewById(R.id.etNightStart);
        etNightEnd = (EditText) findViewById(R.id.etNightEnd);
        btnTest = (Button) findViewById(R.id.btnTest);
        txtTestResult = (TextView) findViewById(R.id.txtTestResult);

        InverterConfig cfg = InverterConfig.load(this);
        etLux1Ip.setText(cfg.lux1Ip); etLux1Dongle.setText(cfg.lux1DongleSn); etLux1Inv.setText(cfg.lux1InvSn);
        etLux2Ip.setText(cfg.lux2Ip); etLux2Dongle.setText(cfg.lux2DongleSn); etLux2Inv.setText(cfg.lux2InvSn);
        etDeye1Ip.setText(cfg.deye1Ip); etDeye1Sn.setText(String.valueOf(cfg.deye1LoggerSn));
        etDeye2Ip.setText(cfg.deye2Ip); etDeye2Sn.setText(String.valueOf(cfg.deye2LoggerSn));
        etLowSoc.setText(String.valueOf(cfg.lowSocThreshold));
        etNightStart.setText(String.valueOf(cfg.nightStartHour));
        etNightEnd.setText(String.valueOf(cfg.nightEndHour));

        btnTest.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { runConnectionTest(); } });
        ((Button) findViewById(R.id.btnCancel)).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        ((Button) findViewById(R.id.btnSave)).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveSettings(); } });
    }

    private void runConnectionTest() {
        final String l1Ip = etLux1Ip.getText().toString().trim(), l1D = etLux1Dongle.getText().toString().trim(), l1I = etLux1Inv.getText().toString().trim();
        final String l2Ip = etLux2Ip.getText().toString().trim(), l2D = etLux2Dongle.getText().toString().trim(), l2I = etLux2Inv.getText().toString().trim();
        final String d1Ip = etDeye1Ip.getText().toString().trim(), d2Ip = etDeye2Ip.getText().toString().trim();
        final long d1Sn, d2Sn;
        try {
            d1Sn = Long.parseLong(etDeye1Sn.getText().toString().trim());
            d2Sn = Long.parseLong(etDeye2Sn.getText().toString().trim());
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
                LuxpowerClient.LuxData l1 = LuxpowerClient.readInverter(l1Ip, InverterConfig.LUX_PORT, l1D, l1I);
                sb.append("LUX #1 (").append(l1Ip).append("): ").append(l1.online ? "OK (FV " + l1.pvPowerW + "W, SOC " + l1.soc + "%)" : l1.errorMsg).append("\n");
                updateTestLog(sb.toString());
                LuxpowerClient.LuxData l2 = LuxpowerClient.readInverter(l2Ip, InverterConfig.LUX_PORT, l2D, l2I);
                sb.append("LUX #2 (").append(l2Ip).append("): ").append(l2.online ? "OK (FV " + l2.pvPowerW + "W, SOC " + l2.soc + "%)" : l2.errorMsg).append("\n");
                updateTestLog(sb.toString());
                DeyeSolarmanClient.DeyeData d1 = DeyeSolarmanClient.readInverter(d1Ip, InverterConfig.DEYE_PORT, d1Sn);
                sb.append("DEYE #1 (").append(d1Ip).append("): ").append(d1.online ? "OK (FV " + d1.pvPowerW + "W, RID " + d1.gridExportW + "W)" : d1.errorMsg).append("\n");
                updateTestLog(sb.toString());
                DeyeSolarmanClient.DeyeData d2 = DeyeSolarmanClient.readInverter(d2Ip, InverterConfig.DEYE_PORT, d2Sn);
                sb.append("DEYE #2 (").append(d2Ip).append("): ").append(d2.online ? "OK (FV " + d2.pvPowerW + "W, RID " + d2.gridExportW + "W)" : d2.errorMsg);
                uiHandler.post(new Runnable() { @Override public void run() { txtTestResult.setText(sb.toString()); btnTest.setEnabled(true); } });
            }
        }).start();
    }

    private void updateTestLog(final String text) {
        uiHandler.post(new Runnable() { @Override public void run() { txtTestResult.setText(text + "Verifica successiva..."); } });
    }

    private void saveSettings() {
        try {
            int lowSoc = Integer.parseInt(etLowSoc.getText().toString().trim());
            int nStart = Integer.parseInt(etNightStart.getText().toString().trim());
            int nEnd = Integer.parseInt(etNightEnd.getText().toString().trim());
            if (lowSoc < 0 || lowSoc > 100) { Toast.makeText(this, "SOC deve essere tra 0 e 100", Toast.LENGTH_LONG).show(); return; }
            if (nStart < 0 || nStart > 23 || nEnd < 0 || nEnd > 23) { Toast.makeText(this, "Orari tra 0 e 23", Toast.LENGTH_LONG).show(); return; }
            InverterConfig cfg = new InverterConfig();
            cfg.lux1Ip = etLux1Ip.getText().toString(); cfg.lux1DongleSn = etLux1Dongle.getText().toString(); cfg.lux1InvSn = etLux1Inv.getText().toString();
            cfg.lux2Ip = etLux2Ip.getText().toString(); cfg.lux2DongleSn = etLux2Dongle.getText().toString(); cfg.lux2InvSn = etLux2Inv.getText().toString();
            cfg.deye1Ip = etDeye1Ip.getText().toString(); cfg.deye1LoggerSn = Long.parseLong(etDeye1Sn.getText().toString().trim());
            cfg.deye2Ip = etDeye2Ip.getText().toString(); cfg.deye2LoggerSn = Long.parseLong(etDeye2Sn.getText().toString().trim());
            cfg.lowSocThreshold = lowSoc; cfg.nightStartHour = nStart; cfg.nightEndHour = nEnd;
            cfg.save(this);
            Toast.makeText(this, "Impostazioni salvate", Toast.LENGTH_SHORT).show();
            finish();
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Controlla i campi numerici (seriali Deye, SOC, orari)", Toast.LENGTH_LONG).show();
        }
    }
}