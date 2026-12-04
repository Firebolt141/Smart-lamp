package com.lampbridge;

/** Talks to the mock Tapo bulb: reads, sets, and checks a wrong password is refused. */
public class TapoTest {
    public static void main(String[] args) throws Exception {
        String url = args[0], email = args[1], password = args[2];

        TapoBulb bulb = new TapoBulb(new Klap(url, email, password));
        TapoBulb.State before = bulb.read();
        System.out.println("read: on=" + before.on + " brightness=" + before.brightness
                + " kelvin=" + before.kelvin);
        if (before.on || before.brightness != 50 || before.kelvin != 3000) fail("wrong first read");

        bulb.setPower(true);
        bulb.setLight(20, 5000);
        bulb.setLight(20, 9999); // clamped to the bulb's range, then...
        bulb.setLight(20, 5000); // ...put back for the final check
        TapoBulb.State after = bulb.read();
        if (!after.on || after.brightness != 20 || after.kelvin != 5000) fail("wrong final read");
        System.out.println("set and read back: ok (" + after.brightness + "%, " + after.kelvin + " K)");

        try {
            new TapoBulb(new Klap(url, email, password + "x")).read();
            fail("a wrong password was accepted");
        } catch (Klap.WrongLogin expected) {
            System.out.println("wrong password refused: ok");
        }
    }

    private static void fail(String why) {
        System.out.println("FAIL: " + why);
        System.exit(1);
    }
}
