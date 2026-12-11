package it.monitor.fv;

import java.io.EOFException;
import java.io.IOException;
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
        public int loadPowerW = 0, battPowerW = 0, soc = 0, soh = 0;
        public double pv1Volt = 0.0, pv2Volt = 0.0, epsFreqHz = 0.0;
        public double battVolt = 0.0, dailyPvKwh = 0.0, dailyLoadKwh = 0.0;
        public double dailyBattChgKwh = 0.0, dailyBattDischgKwh = 0.0;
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

            String dSn = dongleSn.trim();
            String iSn = invSn.trim();

            out.write(buildReadInputPacket(dSn, iSn, 0, 40));
            out.flush();

            PacketPayload pkt0 = readTranslatedInputResponse(in, 0, 40);
            byte[] buf = pkt0.packet;
            int r = pkt0.dataOffset;

            double vPv1 = readU16LE(buf, r + (1 * 2)) / 10.0;
            double vPv2 = readU16LE(buf, r + (2 * 2)) / 10.0;
            double vBat = readU16LE(buf, r + (4 * 2)) / 10.0;
            // Registro 5 Luxpower: byte basso = SOC (0-100%), byte alto = SOH (0-100%)
            int reg5 = readU16LE(buf, r + (5 * 2));
            int soc = Math.max(0, Math.min(100, reg5 & 0xFF));
            int soh = Math.max(0, Math.min(100, (reg5 >> 8) & 0xFF));

            int pv1 = readU16LE(buf, r + (7 * 2));
            int pv2 = readU16LE(buf, r + (8 * 2));
            int pChg = readU16LE(buf, r + (10 * 2));
            int pDis = readU16LE(buf, r + (11 * 2));
            int pInv = (short) readU16LE(buf, r + (16 * 2));
            // Registro 23 = Feps (0.01 Hz); Registro 24 = Peps (potenza attiva EPS in W); Registro 27 = Ptouser (W)
            double fEps = readU16LE(buf, r + (23 * 2)) / 100.0;
            int pEps = readU16LE(buf, r + (24 * 2));
            int pToUser = readU16LE(buf, r + (27 * 2));
            double ePv1 = readU16LE(buf, r + (28 * 2)) / 10.0;
            double ePv2 = readU16LE(buf, r + (29 * 2)) / 10.0;
            double eInv = readU16LE(buf, r + (31 * 2)) / 10.0;
            double eBattChg = readU16LE(buf, r + (33 * 2)) / 10.0;
            double eBattDischg = readU16LE(buf, r + (34 * 2)) / 10.0;
            double eEps = readU16LE(buf, r + (35 * 2)) / 10.0;

            data.online = true;
            if (vBat < 10.0 || vBat > 80.0) {
                vBat = 0.0;
            }
            data.pv1PowerW = pv1;
            data.pv2PowerW = pv2;
            data.pvPowerW = pv1 + pv2;
            data.pv1Volt = vPv1;
            data.pv2Volt = vPv2;
            data.epsFreqHz = fEps;
            data.battVolt = vBat;
            data.soc = soc;
            data.soh = soh;
            data.battPowerW = pChg - pDis;
            data.loadPowerW = (pEps > 0) ? pEps : ((pInv > 0) ? pInv : pToUser);
            data.dailyPvKwh = ePv1 + ePv2;
            data.dailyLoadKwh = (eEps > 0.0) ? eEps : eInv;
            data.dailyBattChgKwh = eBattChg;
            data.dailyBattDischgKwh = eBattDischg;

            try {
                out.write(buildReadInputPacket(dSn, iSn, 40, 40));
                out.flush();
                PacketPayload pkt40 = readTranslatedInputResponse(in, 40, 40);
                byte[] buf40 = pkt40.packet;
                int r40 = pkt40.dataOffset;
                int tIn = (short) readU16LE(buf40, r40 + ((64 - 40) * 2));
                int tR1 = (short) readU16LE(buf40, r40 + ((65 - 40) * 2));
                int tR2 = (short) readU16LE(buf40, r40 + ((66 - 40) * 2));
                data.tempInnerC = tIn;
                data.tempRadiatorC = Math.max(tR1, tR2);
            } catch (Exception ignored) {}
        } catch (SocketTimeoutException e) {
            data.errorMsg = "Timeout (IP irraggiungibile o porta " + port + " bloccata)";
        } catch (ConnectException e) {
            data.errorMsg = "Connessione rifiutata (porta " + port + " chiusa)";
        } catch (Exception e) {
            String msg = e.getMessage();
            data.errorMsg = (msg != null && msg.length() > 0) ? msg : "Errore lettura Luxpower";
        } finally {
            try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        }
        return data;
    }

    private static final class PacketPayload {
        final byte[] packet;
        final int dataOffset;

        PacketPayload(byte[] packet, int dataOffset) {
            this.packet = packet;
            this.dataOffset = dataOffset;
        }
    }

    private static PacketPayload readTranslatedInputResponse(InputStream in, int expectedStartReg, int expectedCount) throws IOException {
        int expectedPayloadBytes = expectedCount * 2;
        for (int attempt = 0; attempt < 8; attempt++) {
            byte[] pkt = readLuxFrame(in);
            int tcpFunc = pkt[7] & 0xFF;
            if (tcpFunc == 0xC1) {
                // Heartbeat dongle (19 byte): ignora e leggi il frame successivo
                continue;
            }
            if (tcpFunc != 0xC2 || pkt.length < 37) {
                continue;
            }
            int dataLen = readU16LE(pkt, 18);
            if (dataLen < 17 + expectedPayloadBytes || 20 + dataLen > pkt.length) {
                throw new IOException("Lunghezza payload Luxpower non valida (" + dataLen + ")");
            }
            int expectedCrc = crc16Modbus(pkt, 20, dataLen - 2);
            int actualCrc = readU16LE(pkt, 20 + dataLen - 2);
            if (expectedCrc != actualCrc) {
                throw new IOException("Errore CRC risposta Luxpower");
            }
            int devFunc = pkt[21] & 0xFF;
            int respStartReg = readU16LE(pkt, 32);
            if (devFunc != 0x04 || respStartReg != expectedStartReg) {
                continue;
            }
            int dataOffset = 20 + dataLen - 2 - expectedPayloadBytes;
            if (dataOffset < 34 || dataOffset + expectedPayloadBytes > 20 + dataLen - 2) {
                throw new IOException("Offset registri Luxpower non valido");
            }
            return new PacketPayload(pkt, dataOffset);
        }
        throw new IOException("Nessuna risposta dati valida dal dongle Luxpower (verifica seriali)");
    }

    private static byte[] readLuxFrame(InputStream in) throws IOException {
        int skipped = 0;
        int prev = -1;
        boolean found = false;
        while (skipped < 512) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("Nessuna risposta (controlla seriale dongle/inverter)");
            }
            if (prev == 0xA1 && b == 0x1A) {
                found = true;
                break;
            }
            prev = b;
            skipped++;
        }
        if (!found) {
            throw new IOException("Header Luxpower 0xA11A non trovato");
        }

        byte[] hdrRest = new byte[4];
        readFully(in, hdrRest, 0, 4);
        int frameLen = ((hdrRest[2] & 0xFF) | ((hdrRest[3] & 0xFF) << 8));
        if (frameLen < 13 || frameLen > 512) {
            throw new IOException("Lunghezza frame Luxpower non valida (" + frameLen + ")");
        }

        byte[] pkt = new byte[6 + frameLen];
        pkt[0] = (byte) 0xA1;
        pkt[1] = (byte) 0x1A;
        pkt[2] = hdrRest[0];
        pkt[3] = hdrRest[1];
        pkt[4] = hdrRest[2];
        pkt[5] = hdrRest[3];
        readFully(in, pkt, 6, frameLen);
        return pkt;
    }

    public static void readFully(InputStream in, byte[] dst, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int n = in.read(dst, off + total, len - total);
            if (n < 0) {
                throw new EOFException("Connessione chiusa dal dongle (" + total + "/" + len + " byte)");
            }
            total += n;
        }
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
