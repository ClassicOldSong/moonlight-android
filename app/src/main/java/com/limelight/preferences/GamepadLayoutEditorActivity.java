package com.limelight.preferences;

import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.limelight.binding.input.virtual_controller.GamepadLayouts;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.utils.UiHelper;

public class GamepadLayoutEditorActivity extends AppCompatActivity {
    public static final String EXTRA_LAYOUT = "layout";

    private VirtualController controller;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GamepadLayouts.setSessionLayout(getIntent().getStringExtra(EXTRA_LAYOUT));
        UiHelper.setLocale(this);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        hideSystemUi();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        controller = new VirtualController(null, root, this);
        controller.refreshLayout();
        String opened = getIntent().getStringExtra(EXTRA_LAYOUT);
        controller.setOnEditEnd(() -> {
            // Save as new switched to a new layout: tell settings to select it
            String now = GamepadLayouts.sessionLayout();
            if (now != null && !now.equals(opened)) {
                setResult(RESULT_OK, new Intent().putExtra(EXTRA_LAYOUT, now));
            }
            finish();
        });
        controller.startEditing();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    @Override
    public void onBackPressed() {
        controller.requestExit();
    }

    @Override
    protected void onDestroy() {
        GamepadLayouts.setSessionLayout(null);
        super.onDestroy();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
}
