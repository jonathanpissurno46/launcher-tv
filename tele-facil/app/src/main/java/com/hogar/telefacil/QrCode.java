package com.hogar.telefacil;

import java.nio.charset.StandardCharsets;

/**
 * Generador de códigos QR mínimo (modo byte, corrección L, versiones 1 a 5).
 * Suficiente para una dirección web corta como http://192.168.0.10:8765/abc123.
 */
final class QrCode {
    private static final int[] TOTAL = {0, 26, 44, 70, 100, 134};
    private static final int[] EC = {0, 7, 10, 15, 20, 26};

    final int size;
    final boolean[][] dark;      // [fila][columna]
    private final boolean[][] fn;

    private QrCode(int version) {
        size = 17 + 4 * version;
        dark = new boolean[size][size];
        fn = new boolean[size][size];
    }

    static QrCode encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int v = 1;
        while (v <= 5 && 4 + 8 + 8 * data.length > (TOTAL[v] - EC[v]) * 8) v++;
        if (v > 5) throw new IllegalArgumentException("Texto demasiado largo para el QR");
        QrCode q = new QrCode(v);
        q.drawFunctionPatterns(v);
        byte[] cw = q.codewords(data, v);
        q.drawCodewords(cw);
        int best = 0, bestPenalty = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            q.applyMask(m);
            q.drawFormat(m);
            int p = q.penalty();
            if (p < bestPenalty) { bestPenalty = p; best = m; }
            q.applyMask(m); // deshacer
        }
        q.applyMask(best);
        q.drawFormat(best);
        return q;
    }

    // ---------------------------------------------------------------- patrones fijos

    private void set(int x, int y, boolean d) { dark[y][x] = d; fn[y][x] = true; }

    private void drawFunctionPatterns(int v) {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        if (v >= 2) {
            int c = size - 7;
            for (int dy = -2; dy <= 2; dy++)
                for (int dx = -2; dx <= 2; dx++)
                    set(c + dx, c + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        drawFormat(0); // reserva la zona de formato
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                set(x, y, d != 2 && d != 4);
            }
    }

    private void drawFormat(int mask) {
        int data = (1 << 3) | mask; // corrección L = 01
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    // ---------------------------------------------------------------- datos

    private byte[] codewords(byte[] data, int v) {
        int dataLen = TOTAL[v] - EC[v];
        int[] bits = new int[dataLen * 8];
        int n = 0;
        n = put(bits, n, 0b0100, 4);
        n = put(bits, n, data.length, 8);
        for (byte b : data) n = put(bits, n, b & 0xFF, 8);
        n = Math.min(n + 4, dataLen * 8);                 // terminador
        n = (n + 7) / 8 * 8;                               // completar byte
        byte[] out = new byte[TOTAL[v]];
        for (int i = 0; i < n; i++) if (bits[i] == 1) out[i >>> 3] |= (byte) (0x80 >>> (i & 7));
        for (int i = n / 8, pad = 0; i < dataLen; i++, pad ^= 1) out[i] = (byte) (pad == 0 ? 0xEC : 0x11);
        byte[] div = rsDivisor(EC[v]);
        byte[] ec = rsRemainder(out, dataLen, div);
        System.arraycopy(ec, 0, out, dataLen, ec.length);
        return out;
    }

    private static int put(int[] bits, int n, int val, int len) {
        for (int i = len - 1; i >= 0; i--) bits[n++] = (val >>> i) & 1;
        return n;
    }

    private void drawCodewords(byte[] cw) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++)
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < cw.length * 8) {
                        dark[y][x] = ((cw[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (fn[y][x]) continue;
                boolean inv;
                switch (m) {
                    case 0: inv = (x + y) % 2 == 0; break;
                    case 1: inv = y % 2 == 0; break;
                    case 2: inv = x % 3 == 0; break;
                    case 3: inv = (x + y) % 3 == 0; break;
                    case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                    case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (inv) dark[y][x] = !dark[y][x];
            }
    }

    /** Penalización simplificada (filas/columnas iguales y bloques 2x2 y equilibrio). */
    private int penalty() {
        int p = 0, darkCount = 0;
        for (int y = 0; y < size; y++) {
            int runX = 1, runY = 1;
            for (int x = 0; x < size; x++) {
                if (dark[y][x]) darkCount++;
                if (x > 0) {
                    if (dark[y][x] == dark[y][x - 1]) { if (++runX == 5) p += 3; else if (runX > 5) p++; } else runX = 1;
                    if (dark[x][y] == dark[x - 1][y]) { if (++runY == 5) p += 3; else if (runY > 5) p++; } else runY = 1;
                }
                if (x > 0 && y > 0 && dark[y][x] == dark[y - 1][x] && dark[y][x] == dark[y][x - 1] && dark[y][x] == dark[y - 1][x - 1]) p += 3;
            }
        }
        int total = size * size;
        p += Math.abs(darkCount * 20 - total * 10) / total * 10;
        return p;
    }

    // ---------------------------------------------------------------- Reed-Solomon

    private static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }

    private static byte[] rsRemainder(byte[] data, int len, byte[] div) {
        byte[] r = new byte[div.length];
        for (int k = 0; k < len; k++) {
            int factor = (data[k] ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= (byte) mul(div[i] & 0xFF, factor);
        }
        return r;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }
}
