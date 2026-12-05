package com.example.heatstress;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class MainActivity extends Activity {

    private TextView statusText;
    private Button toggleBtn;
    private GLSurfaceView glView;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(40, 60, 40, 40);
        root.setBackgroundColor(Color.parseColor("#121212"));

        TextView title = new TextView(this);
        title.setText("HEAT STRESS TEST");
        title.setTextSize(22f);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setTextSize(15f);
        statusText.setTextColor(Color.LTGRAY);
        statusText.setPadding(0, 24, 0, 24);
        root.addView(statusText);

        toggleBtn = new Button(this);
        toggleBtn.setOnClickListener(v -> {
            if (StressService.isRunning) {
                Intent stop = new Intent(this, StressService.class);
                stop.setAction(StressService.ACTION_STOP);
                startService(stop);
            } else {
                requestPermissionsIfNeeded();
                Intent start = new Intent(this, StressService.class);
                start.setAction(StressService.ACTION_START);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(start);
                } else {
                    startService(start);
                }
            }
            uiHandler.postDelayed(this::updateUiState, 200);
        });
        root.addView(toggleBtn);

        Button batteryBtn = new Button(this);
        batteryBtn.setText("Отключить оптимизацию батареи");
        batteryBtn.setOnClickListener(v -> openBatteryOptimizationSettings());
        root.addView(batteryBtn);

        // OpenGL ES 2.0 окно для прогрева GPU
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(new HeavyGpuRenderer());
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        LinearLayout.LayoutParams glParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 420);
        glParams.topMargin = 36;
        glView.setLayoutParams(glParams);
        root.addView(glView);

        setContentView(root);
        updateUiState();
    }

    private void updateUiState() {
        int cores = Runtime.getRuntime().availableProcessors();
        String arch = Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS[0] : "unknown";
        String state = StressService.isRunning ? "РАБОТАЕТ (CPU + RAM в фоне)" : "ОСТАНОВЛЕН";

        statusText.setText(
                "Статус: " + state + "\n" +
                "Устройство: " + Build.MODEL + "\n" +
                "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n" +
                "Ядер CPU: " + cores + " | Архитектура: " + arch
        );
        toggleBtn.setText(StressService.isRunning ? "ОСТАНОВИТЬ НАГРУЗКУ" : "ЗАПУСТИТЬ ПЕЧКУ");
    }

    private void requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
            }
        }
    }

    private void openBatteryOptimizationSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                try {
                    Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                    return;
                } catch (Exception ignored) {
                }
            }
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null) glView.onResume();
        updateUiState();
    }

    @Override
    protected void onPause() {
        if (glView != null) glView.onPause();
        super.onPause();
    }

    // Тяжёлый фрагментный шейдер на OpenGL ES 2.0 (работает даже на старых Adreno 306 / Mali-400)
    private static class HeavyGpuRenderer implements GLSurfaceView.Renderer {
        private int program;
        private float time = 0f;
        private final FloatBuffer quadBuffer;

        private static final String VERTEX_SHADER =
                "attribute vec4 aPos;" +
                "void main() { gl_Position = aPos; }";

        private static final String FRAGMENT_SHADER =
                "precision mediump float;" +
                "uniform float uTime;" +
                "void main() {" +
                "  vec2 uv = gl_FragCoord.xy * 0.01;" +
                "  float acc = 0.0;" +
                "  for (int i = 0; i < 64; i++) {" +
                "    float fi = float(i);" +
                "    acc += sin(uv.x * fi + uTime) * cos(uv.y * fi - uTime);" +
                "  }" +
                "  gl_FragColor = vec4(abs(sin(acc)), abs(cos(acc)), 0.2, 1.0);" +
                "}";

        HeavyGpuRenderer() {
            float[] quad = {
                    -1f, -1f,
                     1f, -1f,
                    -1f,  1f,
                     1f,  1f
            };
            quadBuffer = ByteBuffer.allocateDirect(quad.length * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer();
            quadBuffer.put(quad).position(0);
        }

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            int vs = loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
            int fs = loadShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vs);
            GLES20.glAttachShader(program, fs);
            GLES20.glLinkProgram(program);
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            if (!StressService.isRunning) {
                GLES20.glClearColor(0.08f, 0.08f, 0.08f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                return;
            }
            time += 0.05f;
            GLES20.glUseProgram(program);
            int posHandle = GLES20.glGetAttribLocation(program, "aPos");
            int timeHandle = GLES20.glGetUniformLocation(program, "uTime");

            GLES20.glUniform1f(timeHandle, time);
            GLES20.glEnableVertexAttribArray(posHandle);
            GLES20.glVertexAttribPointer(posHandle, 2, GLES20.GL_FLOAT, false, 0, quadBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(posHandle);
        }

        private int loadShader(int type, String code) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, code);
            GLES20.glCompileShader(shader);
            return shader;
        }
    }
}
