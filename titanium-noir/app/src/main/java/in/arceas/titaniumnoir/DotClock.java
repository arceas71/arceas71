package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Stands in until the user's own clock widget is on the home screen: date and time in dots. */
final class DotClock extends View {
    private static final String CHARS = "0123456789ABCDEFGHIJLMNOPRSTUVWY";
    private static final String[] ROWS = {
        "14,17,19,21,25,17,14", "4,12,4,4,4,4,14", "14,17,1,2,4,8,31", "30,1,1,14,1,1,30", "2,6,10,18,31,2,2",
        "31,16,30,1,1,17,14", "6,8,16,30,17,17,14", "31,1,2,4,8,8,8", "14,17,17,14,17,17,14", "14,17,17,15,1,2,12",
        "14,17,17,31,17,17,17", "30,17,17,30,17,17,30", "14,17,16,16,16,17,14", "30,17,17,17,17,17,30",
        "31,16,16,30,16,16,31", "31,16,16,30,16,16,16", "14,17,16,23,17,17,15", "17,17,17,31,17,17,17",
        "14,4,4,4,4,4,14", "7,2,2,2,2,18,12", "16,16,16,16,16,16,31", "17,27,21,21,17,17,17",
        "17,17,25,21,19,17,17", "14,17,17,17,17,17,14", "30,17,17,30,16,16,16", "30,17,17,30,20,18,17",
        "15,16,16,14,1,1,30", "31,4,4,4,4,4,4", "17,17,17,17,17,17,14", "17,17,17,17,17,10,4",
        "17,17,17,21,21,21,10", "17,17,10,4,4,4,4"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    DotClock(Context c) {
        super(c);
        paint.setShadowLayer(6, 0, 2, 0x99000000);
        setContentDescription("Clock");
    }

    @Override protected void onDraw(Canvas c) {
        Date now = new Date();
        boolean day = android.text.format.DateFormat.is24HourFormat(getContext());
        String date = new SimpleDateFormat("EEE d MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US);
        String time = new SimpleDateFormat(day ? "HH:mm" : "h:mm", Locale.US).format(now);
        // Measured on a 3 wide, 2 tall space, 408 by 378 units.
        float k = Math.min(getWidth() / 408f, getHeight() / 378f);
        float x = (getWidth() - 408 * k) / 2, y = (getHeight() - 378 * k) / 2;
        paint.setShader(null);
        paint.setColor(Ui.alpha(Ui.light, .94f));
        write(c, date, x + 47 * k, y + 117 * k, Math.min(4.2f, 313f / columns(date)) * k);
        // the time is white at the top and takes a little of the accent colour toward the bottom
        float top = y + 166 * k;
        paint.setShader(new LinearGradient(0, top, 0, top + 7 * 13.3f * k,
                new int[]{0xFFFFFFFF, 0xFFF1F6FF, Ui.mix(0xFFFFFFFF, Ui.accent, .55f)}, new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        write(c, time, x + 37 * k, top, 13.3f * k);
        paint.setShader(null);
    }

    private static int width(char ch) { return ch == ':' ? 1 : ch == ' ' ? 2 : 5; }

    private static int columns(String s) {
        int n = -1;
        for (char ch : s.toCharArray()) n += width(ch) + 1;
        return n;
    }

    private void write(Canvas c, String s, float x, float y, float pitch) {
        for (char ch : s.toCharArray()) {
            if (ch == ':') {
                dot(c, x, y + 2 * pitch, pitch);
                dot(c, x, y + 4 * pitch, pitch);
            }
            int i = CHARS.indexOf(ch);
            if (i >= 0) {
                String[] rows = ROWS[i].split(",");
                for (int r = 0; r < 7; r++) {
                    int bits = Integer.parseInt(rows[r]);
                    for (int k = 0; k < 5; k++)
                        if ((bits & (16 >> k)) != 0) dot(c, x + k * pitch, y + r * pitch, pitch);
                }
            }
            x += (width(ch) + 1) * pitch;
        }
    }

    private void dot(Canvas c, float x, float y, float pitch) {
        c.drawCircle(x + pitch / 2, y + pitch / 2, pitch * .46f, paint);
    }
}
