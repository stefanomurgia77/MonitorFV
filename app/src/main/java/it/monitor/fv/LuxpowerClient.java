package it.monitor.fv;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

public class LuxpowerClient {

    public static class LuxData {
        public boolean online = false;
        public String errorMsg = "";
        public int pv1PowerW = 0, pv2PowerW = 0, pvPowerW = 0;
        public int loadPowerW = 0, battPowerW = 0, soc = 0;
        public double battVolt = 0.0, dailyPvKwh = 0.0, dailyLoadKwh = 0.0;
        public int tempInnerC = 0, tempRadiatorC = 0;
    }

    public static LuxData readInverter(String ip, int port, String dongleSn, String invSn) {
        LuxData data = new LuxData();
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(ip.trim(), port), 3000);
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            out.write(buildReadInputPacket(dongleSn.trim(), invSn.trim(), 0, 40));
            out.flush();

            byte[] buf = new byte[256];
            int len = in.read(buf);
            if (len <= 0) { data.errorMsg = "Nessuna risposta (controlla seriale dongle/inverter)"; return data; }
            if (len < 115 || (buf[0] & 0xFF) != 0xA1 || (buf[1] & 0xFF) != 0x1A) {
                data.errorMsg = "Risposta non valida (" + len + " byte - verifica seriali)";
                return data;
            }

            int r = len - 2 - 80;
            double vBat = readU16LE(buf, r + (4 * 2)) / 10.0;
            int rawSoc = readU16LE(buf, r + (5 * 2));
            if (rawSoc > 100 && rawSoc <= 1000) {
                rawSoc = Math.round(rawSoc / 10.0f);
            }
            int soc = Math.max(0, Math.min(100, rawSoc));
            int pv1 = readU16LE(buf, r + (7 * 2));
            int pv2 = readU16LE(buf, r + (8 * 2));
            int pChg = readU16LE(buf, r + (10 * 2));
            int pDis = readU16LE(buf, r + (11 * 2));
            int pInv = readU16LE(buf, r + (16 * 2));
            int pEps = readU16LE(buf, r + (23 * 2));
            double ePv1 = readU16LE(buf, r + (28 * 2)) / 10.0;
            double ePv2 = readU16LE(buf, r + (29 * 2)) / 10.0;
            double eInv = readU16LE(buf, r + (31 * 2)) / 10.0;
            double eEps = readU16LE(buf, r + (35 * 2)) / 10.0;

            data.online = true;
            if (vBat < 10.0 || vBat > 80.0) {
                vBat = 0.0;
            }
            if (soc < 0 || soc > 100) {
                soc = 0;
            }
            data.pv1PowerW = pv1; data.pv2PowerW = pv2; data.pvPowerW = pv1 + pv2;
            data.battVolt = vBat; data.soc = soc; data.battPowerW = pChg - pDis;
            data.loadPowerW = (pEps > 0) ? pEps : pInv;
            data.dailyPvKwh = ePv1 + ePv2;
            data.dailyLoadKwh = (eEps > 0.0) ? eEps : eInv;

            try {
                out.write(buildReadInputPacket(dongleSn.trim(), invSn.trim(), 40, 40));
                out.flush();
                int len40 = in.read(buf);
                if (len40 >= 115 && (buf[0] & 0xFF) == 0xA1 && (buf[1] & 0xFF) == 0x1A) {
                    int r40 = len40 - 2 - 80;
                    int tIn = (short) readU16LE(buf, r40 + ((64 - 40) * 2));
                    int tR1 = (short) readU16LE(buf, r40 + ((65 - 40) * 2));
                    int tR2 = (short) readU16LE(buf, r40 + ((66 - 40) * 2));
                    data.tempInnerC = tIn;
                    data.tempRadiatorC = Math.max(tR1, tR2);
                }
            } catch (Exception ignored) {}
        } catch (SocketTimeoutException e) {
            data.errorMsg = "Timeout (IP irraggiungibile o porta " + port + " bloccata)";
        } catch (ConnectException e) {
            data.errorMsg = "Connessione rifiutata (porta " + port + " chiusa)";
        } catch (Exception e) {
            data.errorMsg = "Errore socket: " + e.getMessage();
        } finally {
            try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        }
        return data;
    }

    private static byte[] buildReadInputPacket(String dongleSn, String invSn, int startReg, int count) throws Exception {
        byte[] pkt = new byte[38];
        pkt[0] = (byte) 0xA1; pkt[1] = (byte) 0x1A;
        pkt[2] = 0x02; pkt[3] = 0x00;
        pkt[4] = 32;   pkt[5] = 0x00;
        pkt[6] = 0x01; pkt[7] = (byte) 0xC2;
        byte[] dBytes = dongleSn.getBytes("US-ASCII");
        System.arraycopy(dBytes, 0, pkt, 8, Math.min(10, dBytes.length));
        pkt[18] = 18; pkt[19] = 0x00;
        pkt[20] = 0x00; pkt[21] = 0x04;
        byte[] iBytes = invSn.getBytes("US-ASCII");
        System.arraycopy(iBytes, 0, pkt, 22, Math.min(10, iBytes.length));
        pkt[32] = (byte) (startReg & 0xFF);
        pkt[33] = (byte) ((startReg >> 8) & 0xFF);
        pkt[34] = (byte) (count & 0xFF);
        pkt[35] = (byte) ((count >> 8) & 0xFF);
        int crc = crc16Modbus(pkt, 20, 16);
        pkt[36] = (byte) (crc & 0xFF);
        pkt[37] = (byte) ((crc >> 8) & 0xFF);
        return pkt;
    }

    private static int readU16LE(byte[] b, int offset) {
        return (b[offset] & 0xFF) | ((b[offset + 1] & 0xFF) << 8);
    }

    public static int crc16Modbus(byte[] data, int offset, int length) {
        int crc = 0xFFFF;
        for (int i = offset; i < offset + length; i++) {
            crc ^= (data[i] & 0xFF);
            for (int j = 0; j < 8; j++) {
                crc = ((crc & 1) != 0) ? ((crc >>> 1) ^ 0xA001) : (crc >>> 1);
            }
        }
        return crc;
    }
}