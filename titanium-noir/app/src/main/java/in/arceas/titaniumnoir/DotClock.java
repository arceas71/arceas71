package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.*;

/** Date and time in a 5x7 dot font. */
final class DotClock extends View {
    private static final String CHARS = "0123456789:ABCDEFGHIJLMNOPRSTUVWY";
    private static final String[] ROWS = {
        "14,17,19,21,25,17,14", "4,12,4,4,4,4,14", "14,17,1,2,4,8,31", "30,1,1,14,1,1,30", "2,6,10,18,31,2,2",
        "31,16,30,1,1,17,14", "6,8,16,30,17,17,14", "31,1,2,4,8,8,8", "14,17,17,14,17,17,14", "14,17,17,15,1,2,12",
        "0,4,0,0,0,4,0", "14,17,17,31,17,17,17", "30,17,17,30,17,17,30", "14,17,16,16,16,17,14", "30,17,17,17,17,17,30",
        "31,16,16,30,16,16,31", "31,16,16,30,16,16,16", "14,17,16,23,17,17,15", "17,17,17,31,17,17,17", "14,4,4,4,4,4,14",
        "7,2,2,2,2,18,12", "16,16,16,16,16,16,31", "17,27,21,21,17,17,17", "17,17,25,21,19,17,17", "14,17,17,17,17,17,14",
        "30,17,17,30,16,16,16", "30,17,17,30,20,18,17", "15,16,16,14,1,1,30", "31,4,4,4,4,4,4", "17,17,17,17,17,17,14",
        "17,17,17,17,17,10,4", "17,17,17,21,21,21,10", "17,17,10,4,4,4,4"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    DotClock(Context c) {
        super(c);
        paint.setColor(0xFFEFF4FB);
        paint.setShadowLayer(6, 0, 2, 0xAA000000);
    }

    @Override protected void onDraw(Canvas c) {
        Date now = new Date();
        String date = new SimpleDateFormat("EEE d MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US);
        String time = new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm", Locale.US).format(now);
        float wide = getWidth() * .9f, left = getWidth() * .05f;
        float big = Math.min(wide / (time.length() * 6 - 1), getHeight() * .6f / 7);
        float small = Math.min(wide / (date.length() * 6 - 1), big * .4f);
        float top = (getHeight() - small * 10 - big * 7) / 2;
        text(c, date, left, top, small);
        text(c, time, left, top + small * 10, big);
    }

    private void text(Canvas c, String s, float x, float y, float d) {
        for (char ch : s.toCharArray()) {
            int i = CHARS.indexOf(ch);
            if (i >= 0) {
                String[] rows = ROWS[i].split(",");
                for (int r = 0; r < 7; r++) {
                    int bits = Integer.parseInt(rows[r]);
                    for (int k = 0; k < 5; k++)
                        if ((bits & (16 >> k)) != 0) c.drawCircle(x + (k + .5f) * d, y + (r + .5f) * d, d * .46f, paint);
                }
            }
            x += 6 * d;
        }
    }
}
