import in.arceas.titaniumnoir.Render;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * Runs the phone's icon renderer over a folder of icon PNGs and writes a before/after contact sheet.
 * Usage: java -cp out Sheet folder sheet.png [shownSize] [perRow]
 */
public class Sheet {
    public static void main(String[] args) throws Exception {
        int s = 144;
        int shown = args.length > 2 ? Integer.parseInt(args[2]) : 106;
        int perRow = args.length > 3 ? Integer.parseInt(args[3]) : 5;
        File[] files = new File(args[0]).listFiles((d, n) -> n.endsWith(".png"));
        Arrays.sort(files);
        int cellW = shown * 2 + 34, cellH = shown + 22;
        int rows = (files.length + perRow - 1) / perRow;
        BufferedImage sheet = new BufferedImage(cellW * perRow + 10, cellH * rows + 10, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new java.awt.Color(0x03040A));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (int i = 0; i < files.length; i++) {
            int[] art = read(files[i], s);
            BufferedImage before = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            before.setRGB(0, 0, s, s, art, 0, s);
            BufferedImage after = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            after.setRGB(0, 0, s, s, Render.tile(s, art, null), 0, s);
            int x = 10 + (i % perRow) * cellW, y = 10 + (i / perRow) * cellH;
            g.drawImage(before, x, y, shown, shown, null);
            g.drawImage(after, x + shown + 8, y, shown, shown, null);
            g.setColor(java.awt.Color.GRAY);
            g.drawString(files[i].getName().replace(".png", ""), x, y + shown + 13);
        }
        g.dispose();
        ImageIO.write(sheet, "png", new File(args[1]));
    }

    /** The icon scaled to s*s, opaque to the corners the way a phone's own two-layer icons are. */
    private static int[] read(File f, int s) throws Exception {
        BufferedImage source = ImageIO.read(f);
        BufferedImage scaled = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(source, 0, 0, s, s, null);
        g.dispose();
        return scaled.getRGB(0, 0, s, s, null, 0, s);
    }
}
