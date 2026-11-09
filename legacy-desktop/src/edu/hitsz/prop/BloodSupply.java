package edu.hitsz.prop;

/**
 * 加血道具
 */
public class BloodSupply extends AbstractProp {

    private int healAmount = 30;

    public BloodSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }


    @Override
    public void activate() {
        System.out.println("BloodSupply activated!");
    }

    public int getHealAmount() {
        return healAmount;
    }
}