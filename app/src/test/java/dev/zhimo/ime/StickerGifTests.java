package dev.zhimo.ime;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.metadata.IIOMetadataNode;

public final class StickerGifTests {
    public static boolean roundTrip() throws Exception {
        check(1, 1, 2);
        check(173, 107, 4);
        return true;
    }
    private static void check(int width, int height, int count) throws Exception {
        int[][] originals = new int[count][width * height];
        int[] levels = {0, 82, 165, 255};
        Random rng = new Random(79);
        for (int[] frame : originals) for(int i=0; i<frame.length; i++) {
            frame[i] = 0xff000000 | levels[rng.nextInt(4)]<<16 | levels[rng.nextInt(4)]<<8 | levels[rng.nextInt(4)];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        StickerGif.write(out,width,height,count,180,(index,pixels)->System.arraycopy(originals[index],0,pixels,0,pixels.length));
        ImageReader reader=ImageIO.getImageReadersByFormatName("GIF").next();
        try(ImageInputStream input=ImageIO.createImageInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            reader.setInput(input);
            if(reader.getNumImages(true)!=count) throw new AssertionError("lost animation frame");
            for(int f=0;f<count;f++){
                BufferedImage image=reader.read(f);
                if(image.getWidth()!=width || image.getHeight()!=height) throw new AssertionError("wrong dimensions");
                int[] decoded=image.getRGB(0,0,width,height,null,0,width);
                if(!java.util.Arrays.equals(decoded,originals[f])) throw new AssertionError("colour or LZW mismatch at frame "+f);
                IIOMetadataNode meta=(IIOMetadataNode)reader.getImageMetadata(f).getAsTree("javax_imageio_gif_image_1.0");
                IIOMetadataNode timing=(IIOMetadataNode)meta.getElementsByTagName("GraphicControlExtension").item(0);
                if(!"18".equals(timing.getAttribute("delayTime"))) throw new AssertionError("frame duration");
                if(f==0) {
                    IIOMetadataNode loop=(IIOMetadataNode)meta.getElementsByTagName("ApplicationExtension").item(0);
                    if(!loop.getAttribute("applicationID").equals("NETSCAPE")
                            || !java.util.Arrays.equals((byte[])loop.getUserObject(),new byte[]{1,0,0})) throw new AssertionError("loop count");
                }
            }
        } finally { reader.dispose(); }
    }
}
