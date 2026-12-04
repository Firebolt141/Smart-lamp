import com.lampbridge.LampState;

/** Checks the warm and cool LED levels for some temperatures. */
public class MixTest {
    public static void main(String[] args) {
        LampState lamp = new LampState((command, cool, warm) -> { });
        lamp.configureMixing(true, 2700, 6500);
        check(lamp, 2700, 100, 255, 0);    // warmest: only the warm LEDs
        check(lamp, 6500, 100, 0, 255);    // coolest: only the cool LEDs
        check(lamp, 3815, 100, 255, 255);  // the middle in mireds: both fully on
        check(lamp, 4600, 100, 106, 255);  // cooler than the middle: warm LEDs eased off
        check(lamp, 3000, 50, 128, 24);    // half brightness, mostly warm
        System.out.println("mixing: all checks passed");
    }

    private static void check(LampState lamp, int kelvin, int percent, int warm, int cool) {
        int[] got = lamp.levels(kelvin, percent);
        if (Math.abs(got[0] - warm) > 2 || Math.abs(got[1] - cool) > 2) {
            System.out.println("FAIL " + kelvin + " K " + percent + "%: warm " + got[0] + " cool "
                    + got[1] + ", expected " + warm + " / " + cool);
            System.exit(1);
        }
    }
}
