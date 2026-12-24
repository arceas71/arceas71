package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/** How things move in the launcher: one set of curves and springs, so every animation feels alike. */
final class Motion {
    private Motion() {}

    /** Quick off the mark with a long, soft landing. */
    static final Interpolator OUT = new PathInterpolator(.16f, 1f, .3f, 1f);
    /** Slow to leave, quick to be gone. */
    static final Interpolator IN = new PathInterpolator(.5f, 0f, 1f, .6f);

    /** A curve that overshoots a little and settles, see Spring.settle. */
    static Interpolator spring(float damping) {
        return t -> Spring.settle(damping, t);
    }

    /** The system's animation speed: 1 normally, more when slowed down, 0 when animations are off. */
    static float speed(Context c) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (RuntimeException e) {
            return 1f;
        }
    }

    /**
     * Brings a view in from smaller and see-through to full size, with a little overshoot. Set the
     * view's pivot first to choose what it grows from.
     */
    static ValueAnimator pop(View v, float from, long duration, long delay, float damping) {
        Interpolator spring = spring(damping);
        v.setScaleX(from);
        v.setScaleY(from);
        v.setAlpha(0f);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(duration);
        a.setStartDelay(delay);
        a.addUpdateListener(x -> {
            float t = x.getAnimatedFraction();
            float k = from + (1 - from) * spring.getInterpolation(t);
            v.setScaleX(k);
            v.setScaleY(k);
            v.setAlpha(Math.min(1f, t * 3f));
        });
        a.start();
        return a;
    }

    /** Starts a view a little low, small and see-through, and lets it rise into place. */
    static void rise(View v, float distance, float scale, long delay, long duration) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(distance);
        v.setScaleX(scale);
        v.setScaleY(scale);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(delay).setDuration(duration).setInterpolator(OUT).start();
    }

    /** Puts a view back as it was, whatever an animation had done to it. */
    static void calm(View v) {
        v.animate().cancel();
        v.setAlpha(1f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
    }

    /**
     * Moves a number toward a target like a weight on a spring, starting at the speed it already has
     * (so a swipe carries on into the move), once per screen frame.
     */
    static final class Chase implements Choreographer.FrameCallback {
        interface Step { void to(float value); }

        private final Context context;
        private Spring.Mass mass;
        private Step step;
        private Runnable end;
        private boolean running;
        private long last;
        private float slow = 1f;

        Chase(Context context) { this.context = context; }

        boolean running() { return running; }

        /**
         * @param velocity units per second
         * @param ratio    1 comes to rest without overshooting; less than 1 swings past and back
         * @param end      called once it has come to rest, not when stopped
         */
        void start(float from, float to, float velocity, float stiffness, float ratio, Step step, Runnable end) {
            stop();
            this.step = step;
            this.end = end;
            slow = speed(context);
            if (slow <= 0f || (from == to && velocity == 0f)) {
                step.to(to);
                if (end != null) end.run();
                return;
            }
            mass = new Spring.Mass(stiffness, ratio);
            mass.x = from;
            mass.v = velocity;
            mass.target = to;
            running = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        void stop() {
            if (!running) return;
            running = false;
            Choreographer.getInstance().removeFrameCallback(this);
        }

        @Override public void doFrame(long nanos) {
            if (!running) return;
            float dt = last == 0 ? 1 / 60f : Math.min(.05f, (nanos - last) / 1e9f);
            last = nanos;
            boolean done = mass.advance(dt / slow);
            step.to(mass.x);
            if (done) {
                running = false;
                if (end != null) end.run();
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }
}
