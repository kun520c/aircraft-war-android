package edu.hitsz.application;

import java.awt.*;

/**
 * 浮动伤害数字，向上飘动并逐渐消失
 */
public class DamageText {

    private int locationX;
    private int locationY;
    private final String text;
    private int alpha = 255;
    private int lifetime;

    public DamageText(int x, int y, int damage) {
        this.locationX = x;
        this.locationY = y;
        this.text = "-" + damage;
        this.lifetime = 20;
    }

    public void forward() {
        locationY -= 1;
        alpha = Math.max(0, alpha - 13);
        lifetime--;
    }

    public boolean notValid() {
        return lifetime <= 0 || alpha <= 0;
    }

    public void paint(Graphics g) {
        g.setColor(new Color(255, 50, 50, alpha));
        g.setFont(new Font("SansSerif", Font.BOLD, 22));
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(text);
        g.drawString(text, locationX - tw / 2, locationY);
    }
}
