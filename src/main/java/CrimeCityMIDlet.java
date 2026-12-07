import javax.microedition.midlet.MIDlet;
import javax.microedition.lcdui.Display;

public class CrimeCityMIDlet extends MIDlet {
    private CrimeCityCanvas canvas;

    public void startApp() {
        if (canvas == null) {
            canvas = new CrimeCityCanvas(this);
            canvas.start();
        }
        Display.getDisplay(this).setCurrent(canvas);
    }

    public void pauseApp() {
        if (canvas != null) {
            canvas.setPaused(true);
        }
    }

    public void destroyApp(boolean unconditional) {
        if (canvas != null) {
            canvas.stop();
        }
    }
}
