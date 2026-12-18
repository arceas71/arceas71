import in.arceas.titaniumnoir.Render;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the launcher's own icon: an N on a dark plate, put through the same renderer as every other icon.
 * Usage: java -cp out MakeIcon app/src/main/res/drawable-nodpi/ic_launcher.png
 */
public class MakeIcon {
    public static void main(String[] args) throws Exception {
        int s = 192;
        BufferedImage art = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = art.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x1A2230));
        g.fillRect(0, 0, s, s);
        double[][] n = {{.27, .25}, {.37, .25}, {.63, .60}, {.63, .25}, {.73, .25}, {.73, .75}, {.63, .75}, {.37, .40}, {.37, .75}, {.27, .75}};
        Polygon p = new Polygon();
        for (double[] v : n) p.addPoint((int) Math.round(v[0] * s), (int) Math.round(v[1] * s));
        g.setColor(Color.WHITE);
        g.fillPolygon(p);
        g.dispose();
        int[] px = Render.tile(s, art.getRGB(0, 0, s, s, null, 0, s), null);
        BufferedImage out = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, s, s, px, 0, s);
        File f = new File(args[0]);
        f.getParentFile().mkdirs();
        ImageIO.write(out, "png", f);
    }
}
