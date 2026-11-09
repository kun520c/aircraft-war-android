package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

import edu.hitsz.aircraftwar.core.Difficulty;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TextView message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setText(getString(R.string.bootstrap_message, Difficulty.values().length));
        setContentView(message);
    }
}
