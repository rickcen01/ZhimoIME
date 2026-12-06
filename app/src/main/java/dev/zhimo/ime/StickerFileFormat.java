package dev.zhimo.ime;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;

/** Reads the structure of local image containers without decoding pixels or trusting their names. */
final class StickerFileFormat {
    static final int HEADER_BYTES = 12;
    static final long MAX_BYTES = 32L * 1024 * 1024;
    private static final int WEBP = 0x57454250;

    static boolean supportedHeader(byte[] bytes, int length) {
        if (length < HEADER_BYTES) return false;
        return (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                    && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a')
                || (bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xd8 && bytes[2] == (byte) 0xff)
                || (bytes[0] == (byte) 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                    && bytes[4] == 13 && bytes[5] == 10 && bytes[6] == 26 && bytes[7] == 10)
                || (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P');
    }

    /** Zero for incomplete or unsupported input, one for a still, actual frame count for animation.
     * The caller retains the file and must seek before reading it again. */
    static int frameCount(RandomAccessFile file) throws IOException {
        return frameCount(file.getChannel());
    }

    static int frameCount(SeekableByteChannel file) throws IOException {
        long length = file.size();
        if (length < HEADER_BYTES || length > MAX_BYTES) return 0;
        file.position(0);
        DataInputStream raw = new DataInputStream(Channels.newInputStream(file));
        byte[] header = new byte[HEADER_BYTES];
        raw.readFully(header);
        if (!supportedHeader(header, header.length)) return 0;
        if ((header[0] & 255) == 0xff) {
            file.position(length - 2);
            return raw.readUnsignedShort() == 0xffd9 ? 1 : 0;
        }
        file.position(0);
        InputStream seekable = new FilterInputStream(Channels.newInputStream(file)) {
            @Override public long skip(long n) throws IOException {
                file.position(file.position() + n);
                return n;
            }
        };
        return frames(header[0], new Cursor(seekable, length));
    }

    static int frameCount(byte[] bytes) throws IOException {
        int length = bytes.length;
        if (length > MAX_BYTES || !supportedHeader(bytes, length)) return 0;
        if ((bytes[0] & 255) == 0xff) return bytes[length - 2] == (byte)0xff && bytes[length - 1] == (byte)0xd9 ? 1 : 0;
        return frames(bytes[0], new Cursor(new ByteArrayInputStream(bytes), length));
    }

    private static int frames(byte signature, Cursor in) throws IOException {
        try {
            switch (signature & 255) {
                case 'G': return gif(in);
                case 'R': return webp(in);
                default: return png(in);
            }
        } catch (EOFException truncated) { return 0; }
    }

    private static int gif(Cursor in) throws IOException {
        in.skip(10);
        int palette = in.byteValue();
        in.skip(2 + paletteBytes(palette));
        int frames = 0;
        while (in.left > 0) {
            int tag = in.byteValue();
            if (tag == 0x3b) return in.left == 0 ? frames : 0;
            if (tag == 0x21) {
                in.skip(1); // Extension label, followed by data sub-blocks.
            } else if (tag == 0x2c) {
                in.skip(8);
                in.skip(paletteBytes(in.byteValue()));
                int codeSize = in.byteValue();
                if (codeSize < 1 || codeSize > 8) return 0;
                frames++;
            } else return 0;
            int size = in.byteValue();
            if (tag == 0x2c && size == 0) return 0;
            while (size != 0) { in.skip(size); size = in.byteValue(); }
        }
        return 0;
    }

    private static int paletteBytes(int packed) {
        return (packed & 128) == 0 ? 0 : 6 << (packed & 7);
    }

    private static int png(Cursor in) throws IOException {
        in.skip(8);
        if (in.word() != 13 || in.word() != 0x49484452) return 0; // IHDR
        in.skip(17);
        long declared = 0, sequence = 0;
        int frames = 0;
        boolean imageData = false, frameData = false, frameUsesIdat = false;
        while (in.left >= 12) {
            long size = Integer.toUnsignedLong(in.word());
            int tag = in.word();
            if (size > in.left - 4) return 0;
            switch (tag) {
                case 0x6163544c: // acTL
                    if (size != 8 || declared != 0 || imageData) return 0;
                    declared = Integer.toUnsignedLong(in.word());
                    if (declared == 0) return 0;
                    in.skip(4);
                    break;
                case 0x6663544c: // fcTL
                    if (size != 26 || declared == 0 || (frames > 0 && !frameData)
                            || Integer.toUnsignedLong(in.word()) != sequence++) return 0;
                    frames++;
                    frameData = false;
                    frameUsesIdat = !imageData;
                    in.skip(22);
                    break;
                case 0x49444154: // IDAT also exists in a static PNG.
                    imageData |= size > 0;
                    if (frameUsesIdat) frameData |= size > 0;
                    in.skip(size);
                    break;
                case 0x66644154: // fdAT
                    if (size < 4 || frames == 0 || frameUsesIdat || !imageData
                            || Integer.toUnsignedLong(in.word()) != sequence++) return 0;
                    frameData |= size > 4;
                    in.skip(size - 4);
                    break;
                case 0x49454e44: // IEND
                    if (size != 0 || !imageData || in.left != 4 || in.word() != 0xae426082) return 0;
                    if (declared == 0) return 1;
                    return frames == declared && frameData ? frames : 0;
                default: in.skip(size);
            }
            in.skip(4); // Chunk CRC follows the payload.
        }
        return 0;
    }

    private static int webp(Cursor in) throws IOException {
        in.skip(4);
        long riffBytes = in.littleWord();
        if (riffBytes != in.left || in.word() != WEBP) return 0;
        int frames = 0;
        boolean animationFlag = false, animationHeader = false, still = false;
        while (in.left >= 8) {
            int tag = in.word();
            long size = in.littleWord();
            long padded = size + (size & 1);
            if (padded > in.left) return 0;
            switch (tag) {
                case 0x56503858: // VP8X
                    if (size != 10) return 0;
                    animationFlag = (in.byteValue() & 2) != 0;
                    in.skip(9);
                    break;
                case 0x414e494d: // ANIM
                    if (!animationFlag || size != 6 || animationHeader) return 0;
                    animationHeader = true;
                    in.skip(size);
                    break;
                case 0x414e4d46: // ANMF
                    if (!animationHeader || !webpFrame(in, size)) return 0;
                    frames++;
                    in.skip(size & 1);
                    break;
                default:
                    if (webpBitstream(tag)) still |= size > 0;
                    in.skip(padded);
            }
        }
        if (in.left != 0) return 0;
        return animationFlag ? frames : still ? 1 : 0;
    }

    private static boolean webpFrame(Cursor in, long size) throws IOException {
        if (size < 24) return false;
        long end = in.left - size;
        in.skip(16); // Frame rectangle, duration and blending flags.
        boolean image = false;
        while (in.left - end >= 8) {
            int tag = in.word();
            long bytes = in.littleWord();
            long padded = bytes + (bytes & 1);
            if (padded > in.left - end) return false;
            if (webpBitstream(tag)) image |= bytes > 0;
            in.skip(padded);
        }
        return in.left == end && image;
    }

    private static boolean webpBitstream(int tag) { return tag == 0x56503820 || tag == 0x5650384c; }

    /** Buffer short metadata reads and seek across payloads without loading them into memory. */
    private static final class Cursor {
        final DataInputStream stream;
        long left;
        Cursor(InputStream input, long length) {
            left = length;
            stream = new DataInputStream(new BufferedInputStream(input));
        }
        int byteValue() throws IOException {
            if (left < 1) throw new EOFException(); left--;
            return stream.readUnsignedByte();
        }
        int word() throws IOException {
            if (left < 4) throw new EOFException(); left -= 4;
            return stream.readInt();
        }
        long littleWord() throws IOException { return Integer.toUnsignedLong(Integer.reverseBytes(word())); }
        void skip(long bytes) throws IOException {
            if (bytes < 0 || bytes > left || stream.skipBytes((int) bytes) != bytes) throw new EOFException();
            left -= bytes;
        }
    }

    private StickerFileFormat() { }
}
