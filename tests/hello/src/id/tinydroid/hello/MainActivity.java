package id.tinydroid.hello;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.*;
public class MainActivity extends Activity {
    int n;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Log.i("Hello", "onCreate");
        setContentView(R.layout.main);
        TextView t = findViewById(R.id.title);
        findViewById(R.id.btn).setOnClickListener(v -> { n++; t.setText("Pressed " + n + " times"); if (n == 3) startActivity(new Intent(this, Second.class)); });
    }
    @Override protected void onResume() { super.onResume(); Log.i("Hello", "onResume"); }
    @Override protected void onPause() { super.onPause(); Log.i("Hello", "onPause"); }
}
