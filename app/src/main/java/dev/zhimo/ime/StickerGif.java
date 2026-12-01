package dev.zhimo.ime;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

/** Opaque, looping GIF89a. Fits one palette to all frames so the same colour stays stable in motion. */
final class StickerGif {
    interface Pixels {
        void read(int frame, int[] argb) throws IOException;
    }

    static void write(OutputStream out, int width, int height, int count, int delayMs, Pixels source) throws IOException {
        if (width < 1 || height < 1 || width > 1024 || height > 1024 || count < 2 || count > 16
                || (long)width * height * count > 12_000_000) throw new IOException("动图尺寸过大");
        int[] pixels = new int[width * height];
        int[] histogram = new int[32768];
        for (int i=0; i<count; i++) {
            source.read(i,pixels);
            for (int pixel : pixels) histogram[bin(pixel)]++;
        }
        int[] palette = palette(histogram);
        short[] indices = new short[histogram.length];
        Arrays.fill(indices,(short)-1);
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        little(out,width); little(out,height);
        out.write(0xf7); out.write(0); out.write(0);
        for (int i=0; i<256; i++) {
            int rgb=palette[Math.min(i,palette.length-1)];
            out.write(rgb>>>16); out.write(rgb>>>8); out.write(rgb);
        }
        out.write(new byte[]{0x21,(byte)0xff,11});
        out.write("NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII));
        out.write(new byte[]{3,1,0,0,0});
        byte[] indexed = new byte[pixels.length];
        int delay = Math.max(2, Math.min(65535,(delayMs+5)/10));
        for (int i=0; i<count; i++) {
            source.read(i,pixels);
            for (int p=0; p<pixels.length; p++) {
                int bin=bin(pixels[p]);
                if (indices[bin] < 0) indices[bin]=(short)nearest(bin,palette);
                indexed[p]=(byte)indices[bin];
            }
            out.write(new byte[]{0x21,(byte)0xf9,4,4});
            little(out,delay); out.write(0); out.write(0);
            out.write(0x2c); little(out,0); little(out,0); little(out,width); little(out,height);
            out.write(0); out.write(8);
            lzw(out,indexed);
        }
        out.write(0x3b);
    }

    private static void little(OutputStream out,int v) throws IOException { out.write(v); out.write(v>>>8); }
    private static int bin(int rgb) { return ((rgb>>>9)&0x7c00) | ((rgb>>>6)&0x03e0) | ((rgb>>>3)&31); }
    private static int expand(int v) { return (v<<3) | (v>>>2); }
    private static int nearest(int bin,int[] palette) {
        int r=expand(bin>>>10), g=expand((bin>>>5)&31), b=expand(bin&31);
        int best=0, distance=Integer.MAX_VALUE;
        for (int i=0; i<palette.length; i++) {
            int dr=r-(palette[i]>>>16), dg=g-((palette[i]>>>8)&255), db=b-(palette[i]&255);
            int d=2*dr*dr+3*dg*dg+db*db;
            if (d<distance) { distance=d; best=i; }
        }
        return best;
    }

    /** Weighted median cut in a 5-bit RGB histogram. Each box tracks only colours actually present. */
    private static final class Box {
        final int[] lo={31,31,31}, hi={0,0,0};
        final long[] sum=new long[3];
        int weight;
        Box(int[] hist,int[] min,int[] max) {
            for (int r=min[0];r<=max[0];r++) for(int g=min[1];g<=max[1];g++) for(int b=min[2];b<=max[2];b++){
                int n=hist[r<<10|g<<5|b];
                if(n==0) continue;
                weight+=n;
                track(0,r,n); track(1,g,n); track(2,b,n);
            }
        }
        void track(int axis,int value,int n) {
            lo[axis]=Math.min(lo[axis],value); hi[axis]=Math.max(hi[axis],value);
            sum[axis]+=(long)n*expand(value);
        }
        int axis() {
            int result=0;
            for (int i=1;i<3;i++) if (hi[i]-lo[i]>hi[result]-lo[result]) result=i;
            return result;
        }
        int priority() {
            int axis=axis();
            return (hi[axis]-lo[axis])*weight;
        }
        int split(int[] hist,int axis) {
            int[] counts=new int[32];
            for(int r=lo[0];r<=hi[0];r++) for(int g=lo[1];g<=hi[1];g++) for(int b=lo[2];b<=hi[2];b++)
                counts[axis==0?r:axis==1?g:b]+=hist[r<<10|g<<5|b];
            int total=0;
            for(int v=lo[axis];v<hi[axis]-1;v++) {
                total+=counts[v];
                if(total*2>=weight) return v;
            }
            return hi[axis]-1;
        }
        int color() { return (int)((sum[0]/weight)<<16 | (sum[1]/weight)<<8 | sum[2]/weight); }
    }

    private static int[] palette(int[] hist) {
        ArrayList<Box> boxes=new ArrayList<>();
        boxes.add(new Box(hist,new int[]{0,0,0},new int[]{31,31,31}));
        while(boxes.size()<256) {
            int index=0;
            for(int i=1;i<boxes.size();i++) if(boxes.get(i).priority()>boxes.get(index).priority()) index=i;
            Box box=boxes.get(index);
            if(box.priority()==0) break;
            int axis=box.axis(), mid=box.split(hist,axis);
            int[] low=box.lo.clone(), high=box.hi.clone();
            high[axis]=mid; low[axis]=mid+1;
            boxes.set(index,new Box(hist,box.lo,high)); boxes.add(new Box(hist,low,box.hi));
        }
        int[] result=new int[boxes.size()];
        for (int i=0;i<result.length;i++) result[i]=boxes.get(i).color();
        return result;
    }

    private static void lzw(OutputStream out, byte[] pixels) throws IOException {
        final int clear=256, end=257;
        int width=9, next=258, prefix=pixels[0]&255;
        int[] keys=new int[8192];
        short[] values=new short[keys.length];
        Arrays.fill(keys,-1);
        Blocks blocks=new Blocks(out);
        blocks.code(clear,width);
        for(int i=1;i<pixels.length;i++) {
            int suffix=pixels[i]&255, key=(prefix<<8)|suffix;
            int slot=((key*0x9e3779b9)>>>19);
            while(keys[slot]!=-1 && keys[slot]!=key) slot=(slot+1)&8191;
            if(keys[slot]==key) { prefix=values[slot]; continue; }
            blocks.code(prefix,width);
            if(next==(1<<width) && width<12) width++;
            if(next<4096) { keys[slot]=key; values[slot]=(short)next++; }
            else {
                blocks.code(clear,width); Arrays.fill(keys,-1); next=258; width=9;
            }
            prefix=suffix;
        }
        blocks.code(prefix,width);
        if(next==(1<<width) && width<12) width++;
        blocks.code(end,width);
        blocks.finish();
    }

    private static final class Blocks {
        final OutputStream out;
        final byte[] block=new byte[255];
        int used,bits,buffer;
        Blocks(OutputStream out) { this.out=out; }
        void code(int code,int width) throws IOException {
            buffer|=code<<bits; bits+=width;
            while(bits>=8) { emit(buffer); buffer>>>=8; bits-=8; }
        }
        void emit(int value) throws IOException {
            block[used++]=(byte)value;
            if(used==block.length) flush();
        }
        void flush() throws IOException {
            if(used>0) { out.write(used); out.write(block,0,used); used=0; }
        }
        void finish() throws IOException {
            if(bits>0) emit(buffer);
            flush(); out.write(0);
        }
    }
}
