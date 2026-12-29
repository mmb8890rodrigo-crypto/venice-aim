package com.venice.ffaim;

// AutoAim en Java (base C++ de H44LAND G)
public class AutoAim {

    public static class Transformable {
        public float x, y, rotation;
        public Transformable(float x, float y) { this.x = x; this.y = y; }
    }

    public float rotationSpeed = 360f;  // grados por segundo
    public float maxRange = 0f;         // 0 = sin límite
    public float deadZonePx = 2f;       // no mover por debajo de esto
    public float maxStepPx = 46f;       // tope de desplazamiento por frame

    public float dx = 0f, dy = 0f;

    private Transformable self = null;
    private Transformable target = null;
    private long lastTick = 0L;

    public void attach(Transformable self) { this.self = self; }

    public void setTarget(float x, float y) { target = new Transformable(x, y); }

    public void clearTarget() {
        target = null;
        dx = 0f;
        dy = 0f;
    }

    public void reset() {
        target = null;
        dx = 0f;
        dy = 0f;
        lastTick = 0L;
        if (self != null) self.rotation = 0f;
    }

    public boolean hasTarget() { return target != null; }

    public void update() {
        dx = 0f;
        dy = 0f;
        if (self == null || target == null) return;

        long now = System.currentTimeMillis();
        float dt = lastTick == 0L ? 0f : (now - lastTick) / 1000f;
        lastTick = now;
        if (dt > 0.2f) dt = 0.2f;

        float ox = target.x - self.x;
        float oy = target.y - self.y;
        float distance = (float) Math.hypot(ox, oy);
        if (maxRange > 0f && distance > maxRange) return;
        if (distance < deadZonePx) return;

        float desired = (float) Math.toDegrees(Math.atan2(oy, ox));

        float delta = desired - self.rotation;
        while (delta > 180f) delta -= 360f;
        while (delta < -180f) delta += 360f;

        float step = rotationSpeed * dt;
        float applied = Math.abs(delta) <= step ? delta : (delta > 0f ? step : -step);
        self.rotation += applied;

        float k = Math.abs(delta) <= step ? 1f : step / Math.abs(delta);
        float mx = ox * k;
        float my = oy * k;

        float mag = (float) Math.hypot(mx, my);
        if (mag > maxStepPx) {
            mx *= maxStepPx / mag;
            my *= maxStepPx / mag;
        }

        dx = mx;
        dy = my;
    }
}
