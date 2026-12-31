package in.arceas.titaniumnoir;

/**
 * The maths of things that move like a weight on a spring. Nothing from Android in here, so the
 * build can check it on a computer (see test/UnitTests.java).
 */
final class Spring {
    private Spring() {}

    /** How many "lifetimes" of fading the move gets, so it is at rest by the end. */
    private static final double DECAY = 7;

    /**
     * How far a weight let go of on a spring has got, 0 at the start and 1 at the end, while t goes
     * from 0 to 1. Below a damping of 1 it overshoots a little before it settles: .7 is a gentle bounce,
     * .55 a lively one, and near 1 there is none.
     */
    static float settle(float damping, float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        double z = Math.max(.05, Math.min(.999, damping));
        double w = DECAY / z, a = z * w, b = w * Math.sqrt(1 - z * z);
        return (float) (1 - Math.exp(-a * t) * (Math.cos(b * t) + a / b * Math.sin(b * t)));
    }

    /**
     * The cascade page effect: every row of icons is a weight on its own spring that chases the page. The lower the
     * row, the softer its spring, so the later it arrives and the more it trails behind a moving finger.
     */
    static float rowStiffness(int row) {
        float w = 70f / (1f + .42f * row);
        return w * w;
    }

    /** How much the rows swing past the page when they catch up: a small, lively settle. */
    static final float ROW_RATIO = .74f;

    /** A weight on a spring, pulled toward a target and keeping the speed it already had. */
    static final class Mass {
        /** Where it is, how fast it is going (per second), and where it is headed. */
        float x, v, target;
        private final float stiffness, damping;

        /** @param ratio 1 comes to rest without overshooting; less than 1 swings past and back */
        Mass(float stiffness, float ratio) {
            this.stiffness = stiffness;
            this.damping = 2 * ratio * (float) Math.sqrt(stiffness);
        }

        /** Lets dt seconds go by. True once it has come to rest on the target. */
        boolean advance(float dt) {
            int steps = Math.max(1, (int) Math.ceil(dt / .004f));
            float h = dt / steps;
            for (int i = 0; i < steps; i++) {
                float acceleration = -stiffness * (x - target) - damping * v;
                v += acceleration * h;
                x += v * h;
            }
            if (Math.abs(x - target) < .0007f && Math.abs(v) < .014f) {
                x = target;
                v = 0;
                return true;
            }
            return false;
        }
    }
}
