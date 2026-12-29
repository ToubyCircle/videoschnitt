package de.videoschnitt;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.zip.CRC32;

/**
 * Behaelter einer Projektdatei: Kennung, dann je Eintrag Name, Stuecke mit ihrer Laenge, eine 0 und die Pruefsumme; zum Schluss ein leerer Name.
 * Die Groesse eines Eintrags muss vorher nicht bekannt sein und ist nicht begrenzt.
 */
final class Pack {
    private static final byte[] MAGIC = {'G', 'Y', 'R', 'O', 'C', 'U', 'T', '1'};
    private static final int PART = 1 << 18;

    private Pack() {}

    static final class Out implements Closeable {
        private final DataOutputStream out;

        Out(OutputStream to) throws IOException { out = new DataOutputStream(to); out.write(MAGIC); }

        /** read: meldet jedes Stueck mit seiner Laenge. */
        void put(String name, InputStream in, LongConsumer read, BooleanSupplier stop) throws IOException {
            if (name.isEmpty()) throw new IllegalArgumentException();
            out.writeUTF(name);
            byte[] part = new byte[PART];
            CRC32 sum = new CRC32();
            for (int n; (n = in.read(part)) >= 0; ) {
                if (stop.getAsBoolean()) throw new IOException("Abgebrochen");
                if (n == 0) continue;
                out.writeInt(n);
                out.write(part, 0, n);
                sum.update(part, 0, n);
                read.accept(n);
            }
            out.writeInt(0);
            out.writeLong(sum.getValue());
        }

        void put(String name, byte[] data) throws IOException { put(name, new java.io.ByteArrayInputStream(data), n -> { }, () -> false); }

        /** Erst damit ist die Datei vollstaendig. */
        void end() throws IOException { out.writeUTF(""); out.flush(); }

        @Override public void close() throws IOException { out.close(); }
    }

    static final class In implements Closeable {
        private final DataInputStream in;
        private boolean inside;

        In(InputStream from) throws IOException {
            in = new DataInputStream(from);
            byte[] head = new byte[MAGIC.length];
            try { in.readFully(head); } catch (EOFException e) { throw new IOException("Das ist keine Projektdatei von Gyrocut."); }
            if (!java.util.Arrays.equals(head, MAGIC)) throw new IOException("Das ist keine Projektdatei von Gyrocut.");
        }

        /** Name des naechsten Eintrags, null am Ende. */
        String next() throws IOException {
            if (inside) copy(null, n -> { }, () -> false);
            try {
                String name = in.readUTF();
                inside = !name.isEmpty();
                return inside ? name : null;
            } catch (EOFException e) { throw new IOException("Die Projektdatei ist unvollständig."); }
        }

        /** Inhalt des Eintrags; to darf null sein, dann wird er nur geprueft. */
        void copy(OutputStream to, LongConsumer read, BooleanSupplier stop) throws IOException {
            byte[] part = new byte[PART];
            CRC32 sum = new CRC32();
            try {
                for (int n; (n = in.readInt()) != 0; ) {
                    if (stop.getAsBoolean()) throw new IOException("Abgebrochen");
                    if (n < 0 || n > PART) throw new IOException("Die Projektdatei ist beschädigt.");
                    in.readFully(part, 0, n);
                    sum.update(part, 0, n);
                    if (to != null) to.write(part, 0, n);
                    read.accept(n);
                }
                if (in.readLong() != sum.getValue()) throw new IOException("Die Projektdatei ist beschädigt.");
            } catch (EOFException e) { throw new IOException("Die Projektdatei ist unvollständig."); }
            inside = false;
        }

        /** Kleiner Eintrag im Ganzen. */
        byte[] bytes(int most) throws IOException {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            copy(all, n -> { if (all.size() > most) throw new IllegalStateException("Die Projektdatei ist beschädigt."); }, () -> false);
            return all.toByteArray();
        }

        @Override public void close() throws IOException { in.close(); }
    }
}
