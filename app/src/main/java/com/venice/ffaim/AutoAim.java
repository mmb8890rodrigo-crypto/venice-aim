package com.venice.ffaim;

import java.util.ArrayList;
import java.util.List;

// Traducción a Java del AutoAim C++ (CREADOR H44LAND G)
public class AutoAim {

    // Sustituto de sf::Transformable
    public static class Transformable {
        public float x, y, rotation;
        public Transformable(float x, float y) { this.x = x; this.y = y; }
    }

    public String enemyTag = "Enemy";   // sin uso aquí: la app trabaja con píxeles
    public float rotationSpeed = 360f;  // grados por segundo
    public float maxRange = 0f;         // 0 = sin límite

    public float dx = 0f, dy = 0f;      // salida: desplazamiento hacia el objetivo
    public Transformable target = null;

    private Transformable self = null;
    private final List<Transformable> enemies = new ArrayList<>();
    private long lastTick = 0L;

    public void attach(Transformable self) { this.self = self; }
    public void addEnemy(Transformable e) { if (e != null && e != self) enemies.add(e); }
    public void clearEnemies() { enemies.clear(); }

    public void reset() {
        enemies.clear();
        target = null;
        dx = 0f;
        dy = 0f;
        lastTick = 0L;
        if (self != null) self.rotation = 0f;
    }

    public void start() {
        target = findClosestEnemy();
        lastTick = System.currentTimeMillis();
    }

    public void update() {
        if (self == null) return;

        long now = System.currentTimeMillis();
        float dt = lastTick == 0L ? 0f : (now - lastTick) / 1000f;
        lastTick = now;

        if (target == null || !isValid(target)) target = findClosestEnemy();
        if (target == null) { dx = 0f; dy = 0f; return; }

        float desired = (float) Math.toDegrees(Math.atan2(target.y - self.y, target.x - self.x));

        float delta = desired - self.rotation;
        while (delta > 180f) delta -= 360f;
        while (delta < -180f) delta += 360f;

        float step = rotationSpeed * dt;
        float applied = Math.abs(delta) <= step ? delta : (delta > 0f ? step : -step);
        self.rotation += applied;

        // Avance completo si ya está alineado, parcial mientras gira
        float k = Math.abs(delta) <= step ? 1f : step / Math.abs(delta);
        dx = (target.x - self.x) * k;
        dy = (target.y - self.y) * k;
    }

    public Transformable findClosestEnemy() {
        Transformable closest = null;
        float closestDistance = Float.POSITIVE_INFINITY;

        for (Transformable enemy : enemies) {
            if (enemy == null || enemy == self) continue;

            float ox = self.x - enemy.x;
            float oy = self.y - enemy.y;
            float distance = (float) Math.hypot(ox, oy);

            if (maxRange > 0f && distance > maxRange) continue;

            if (distance < closestDistance) {
                closestDistance = distance;
                closest = enemy;
            }
        }
        return closest;
    }

    public boolean isValid(Transformable enemy) { return enemy != null; }
}
