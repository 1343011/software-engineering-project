package com.example.campuslostfound;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** Dismiss the IME on a tap outside an editor, without swallowing clicks or scrolls. */
public abstract class KeyboardActivity extends AppCompatActivity {
    private EditText outsideEditor;
    private float downX, downY;
    private boolean moved;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            outsideEditor = null;
            moved = false;
            downX = event.getRawX();
            downY = event.getRawY();
            View focus = getCurrentFocus();
            if (focus instanceof EditText && !contains((EditText) focus, downX, downY)) {
                outsideEditor = (EditText) focus;
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            int slop = ViewConfiguration.get(this).getScaledTouchSlop();
            moved |= Math.abs(event.getRawX() - downX) > slop
                    || Math.abs(event.getRawY() - downY) > slop;
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            outsideEditor = null;
        }
        // Deliver the tap to the original target before the IME changes the layout.
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP) {
            EditText previous = outsideEditor;
            outsideEditor = null;
            View current = getCurrentFocus();
            if (previous != null && !moved && !isFinishing()
                    && !(current instanceof EditText && current != previous)) {
                dismissPageKeyboard();
            }
        }
        return handled;
    }

    private static boolean contains(EditText editor, float x, float y) {
        Rect bounds = new Rect();
        if (!editor.getGlobalVisibleRect(bounds)) return false;
        int[] screen = new int[2], window = new int[2];
        editor.getLocationOnScreen(screen);
        editor.getLocationInWindow(window);
        bounds.offset(screen[0] - window[0], screen[1] - window[1]);
        return bounds.contains((int) x, (int) y);
    }

    protected final void dismissPageKeyboard() {
        View content = findViewById(android.R.id.content);
        if (content == null) return;
        View current = getCurrentFocus();
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(content.getWindowToken(), 0);
        WindowCompat.getInsetsController(getWindow(), content).hide(WindowInsetsCompat.Type.ime());
        if (current instanceof EditText) {
            // A non-editor focus target prevents another text field from reopening the keyboard.
            content.setFocusableInTouchMode(true);
            if (content instanceof ViewGroup)
                ((ViewGroup) content).setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
            content.requestFocus();
            current.clearFocus();
        }
    }
}
