package com.hogar.telefacil;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.Cipher;

/** Cliente ADB mínimo: la app se conecta a la depuración de la propia tele. */
final class Adb implements Shell, Closeable {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final int VERSION = 0x01000000, MAX = 256 * 1024;
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    static final class Msg { int cmd, a0, a1; byte[] data; }

    private final Socket socket = new Socket();
    private final DataInputStream in;
    private final OutputStream out;
    private int nextId = 1;

    /** onAuthorize se llama cuando la tele va a mostrar "¿Permitir depuración USB?". */
    Adb(String host, int port, KeyPair key, Runnable onAuthorize) throws IOException {
        try {
            socket.connect(new InetSocketAddress(host, port), 3000);
            socket.setSoTimeout(10000);
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = socket.getOutputStream();
            send(out, CNXN, VERSION, MAX, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false, offered = false;
            while (true) {
                Msg m = read(in);
                if (m.cmd == CNXN) break;
                if (m.cmd != AUTH || m.a0 != 1) throw new IOException("Respuesta inesperada de la tele");
                if (!signed) {
                    signed = true;
                    send(out, AUTH, 2, 0, sign(key.getPrivate(), m.data));
                } else if (!offered) {
                    offered = true;
                    onAuthorize.run();
                    socket.setSoTimeout(90000);
                    send(out, AUTH, 3, 0, (publicKey((RSAPublicKey) key.getPublic())
                            + " telefacil@tele\0").getBytes(StandardCharsets.UTF_8));
                } else throw new IOException("La tele no autorizó la conexión");
            }
            socket.setSoTimeout(120000);
        } catch (GeneralSecurityException e) {
            socket.close();
            throw new IOException(e);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    @Override public synchronized String run(String cmd) throws IOException {
        int id = nextId++;
        send(out, OPEN, id, 0, ("shell:" + cmd + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        while (true) {
            Msg m = read(in);
            if (m.a1 != id) continue;
            if (m.cmd == WRTE) {
                result.write(m.data);
                send(out, OKAY, id, m.a0, new byte[0]);
            } else if (m.cmd == CLSE) {
                send(out, CLSE, id, m.a0, new byte[0]);
                return new String(result.toByteArray(), StandardCharsets.UTF_8).replace("\r", "").trim();
            }
        }
    }

    @Override public void close() throws IOException { socket.close(); }

    static void send(OutputStream out, int cmd, int a0, int a1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        out.write(b.array());
        out.flush();
    }

    static Msg read(DataInputStream in) throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = b.getInt(); m.a0 = b.getInt(); m.a1 = b.getInt();
        int len = b.getInt();
        b.getInt();
        if (b.getInt() != ~m.cmd || len < 0 || len > 1024 * 1024) throw new IOException("Mensaje ADB no válido");
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    static byte[] sign(PrivateKey key, byte[] token) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key);
        c.update(SHA1_PREFIX);
        return c.doFinal(token);
    }

    /** Clave pública en el formato propio de Android (mincrypt), en base64. */
    static String publicKey(RSAPublicKey k) {
        BigInteger n = k.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(r32.subtract(n.modInverse(r32)).intValue());
        b.put(little(n)).put(little(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(k.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static byte[] little(BigInteger v) {
        byte[] big = v.toByteArray(), r = new byte[256];
        for (int i = 0; i < 256 && i < big.length; i++) r[i] = big[big.length - 1 - i];
        return r;
    }

    static KeyPair loadKey(File f) throws IOException {
        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            if (f.exists()) {
                byte[] d = new byte[(int) f.length()];
                try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(d); }
                // Android no siempre devuelve RSAPrivateCrtKey; el exponente es siempre 65537.
                RSAPrivateKey p = (RSAPrivateKey) kf.generatePrivate(new PKCS8EncodedKeySpec(d));
                return new KeyPair(kf.generatePublic(
                        new RSAPublicKeySpec(p.getModulus(), RSAKeyGenParameterSpec.F4)), p);
            }
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4));
            KeyPair k = g.generateKeyPair();
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(k.getPrivate().getEncoded()); }
            return k;
        } catch (GeneralSecurityException e) { throw new IOException(e); }
    }
}
