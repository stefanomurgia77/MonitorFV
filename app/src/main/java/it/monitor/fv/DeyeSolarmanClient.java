package it.monitor.fv;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

public class DeyeSolarmanClient {

    public static class DeyeData {
        public boolean online = false;
        public boolean hasBattery = false;
        public String errorMsg = "";
        public int pv1PowerW = 0, pv2PowerW = 0, pvPowerW = 0, gridExportW = 0;
        public int soc = 0, battPowerW = 0;
        public double battVolt = 0.0, dailyExportKwh = 0.0, tempDcC = 0.0, tempAcC = 0.0;
    }

    private static double sanitizeTempC(double rawC) {
        return (rawC >= -30.0 && rawC <= 120.0) ? rawC : 0.0;
    }

    public static DeyeData readInverter(String ip, int port, long loggerSerial) {
        DeyeData data = new DeyeData();
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(ip.trim(), port), 3000);
            socket.setSoTimeout(3000);

            int[] powerRegs = readHoldingRegisters(socket, loggerSerial, 169, 23);
            int[] auxRegs = null;
            try { auxRegs = readHoldingRegisters(socket, loggerSerial, 77, 15); } catch (Exception ignored) {}

            int gridSignedW = (short) powerRegs[0];
            double vBat = powerRegs[183 - 169] / 100.0;
            int rawSoc = powerRegs[184 - 169];
            int pv1W = powerRegs[186 - 169];
            int pv2W = powerRegs[187 - 169];
            int pBat = (short) powerRegs[190 - 169];

            data.online = true;
            data.pv1PowerW = pv1W; data.pv2PowerW = pv2W; data.pvPowerW = pv1W + pv2W;
            data.gridExportW = -gridSignedW;
            if (vBat >= 10.0 && vBat <= 80.0 && rawSoc >= 0 && rawSoc <= 100) {
                data.hasBattery = true;
                data.battVolt = vBat;
                data.soc = rawSoc;
                data.battPowerW = pBat;
            }
            if (auxRegs != null) {
                data.dailyExportKwh = auxRegs[0] / 10.0;
                data.tempDcC = sanitizeTempC((auxRegs[90 - 77] - 1000) / 10.0);
                data.tempAcC = sanitizeTempC((auxRegs[91 - 77] - 1000) / 10.0);
            }
        } catch (SocketTimeoutException e) {
            data.errorMsg = "Timeout (IP irraggiungibile o porta " + port + " bloccata)";
        } catch (ConnectException e) {
            data.errorMsg = "Connessione rifiutata (porta " + port + " chiusa)";
        } catch (Exception e) {
            data.errorMsg = e.getMessage();
        } finally {
            try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        }
        return data;
    }

    private static int[] readHoldingRegisters(Socket socket, long serial, int startReg, int count) throws Exception {
        OutputStream out = socket.getOutputStream();
        out.write(buildV5Request(serial, 1, startReg, count));
        out.flush();

        InputStream in = socket.getInputStream();
        byte[] hdr = new byte[3];
        LuxpowerClient.readFully(in, hdr, 0, 3);
        if ((hdr[0] & 0xFF) != 0xA5) {
            throw new IOException("Header Solarman non valido");
        }
        int payloadLen = (hdr[1] & 0xFF) | ((hdr[2] & 0xFF) << 8);
        int totalLen = 13 + payloadLen;
        if (payloadLen < 15 + (count * 2) || totalLen > 512) {
            throw new IOException("Lunghezza risposta Solarman non valida (" + totalLen + " byte)");
        }
        byte[] buf = new byte[totalLen];
        buf[0] = hdr[0];
        buf[1] = hdr[1];
        buf[2] = hdr[2];
        LuxpowerClient.readFully(in, buf, 3, totalLen - 3);
        if (totalLen >= 28 + (count * 2) && (buf[totalLen - 1] & 0xFF) == 0x15) {
            int[] regs = new int[count];
            for (int i = 0; i < count; i++) {
                int idx = 28 + (i * 2);
                regs[i] = ((buf[idx] & 0xFF) << 8) | (buf[idx + 1] & 0xFF);
            }
            return regs;
        }
        throw new IOException("Risposta non valida (" + totalLen + " byte - verifica seriale logger)");
    }

    private static byte[] buildV5Request(long serial, int slaveId, int startReg, int count) {
        byte[] pkt = new byte[36];
        pkt[0] = (byte) 0xA5;
        pkt[1] = 23; pkt[2] = 0x00;
        pkt[3] = 0x10; pkt[4] = 0x45;
        pkt[7]  = (byte) (serial & 0xFF);
        pkt[8]  = (byte) ((serial >> 8) & 0xFF);
        pkt[9]  = (byte) ((serial >> 16) & 0xFF);
        pkt[10] = (byte) ((serial >> 24) & 0xFF);
        pkt[11] = 0x02;
        pkt[26] = (byte) slaveId;
        pkt[27] = 0x03;
        pkt[28] = (byte) ((startReg >> 8) & 0xFF);
        pkt[29] = (byte) (startReg & 0xFF);
        pkt[30] = (byte) ((count >> 8) & 0xFF);
        pkt[31] = (byte) (count & 0xFF);
        int crc = LuxpowerClient.crc16Modbus(pkt, 26, 6);
        pkt[32] = (byte) (crc & 0xFF);
        pkt[33] = (byte) ((crc >> 8) & 0xFF);
        int sum = 0;
        for (int i = 1; i <= 33; i++) sum += (pkt[i] & 0xFF);
        pkt[34] = (byte) (sum & 0xFF);
        pkt[35] = 0x15;
        return pkt;
    }
}