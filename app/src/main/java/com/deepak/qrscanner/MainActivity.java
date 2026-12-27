
package com.deepak.qrscanner;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends ComponentActivity {

    private static final int CAMERA_PERMISSION_REQUEST = 100;

    private PreviewView previewView;
    private TextView resultText;
    private Button torchButton;
    private Camera camera;
    private ExecutorService cameraExecutor;
    private BarcodeScanner qrScanner;
    private final AtomicBoolean scanLocked = new AtomicBoolean(false);
    private boolean torchEnabled = false;
    private String scannedData = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        previewView = findViewById(R.id.previewView);
        resultText = findViewById(R.id.resultText);
        torchButton = findViewById(R.id.torchButton);

        Button scanAgainButton = findViewById(R.id.scanAgainButton);
        Button copyButton = findViewById(R.id.copyButton);
        Button shareButton = findViewById(R.id.shareButton);

        cameraExecutor = Executors.newSingleThreadExecutor();

        BarcodeScannerOptions options =
                new BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build();

        qrScanner = BarcodeScanning.getClient(options);

        torchButton.setOnClickListener(v -> toggleTorch());

        scanAgainButton.setOnClickListener(v -> {
            scannedData = "";
            scanLocked.set(false);
            resultText.setText("Point the camera at a QR code.");
        });

        copyButton.setOnClickListener(v -> copyResult());
        shareButton.setOnClickListener(v -> shareResult());

        if (hasCameraPermission()) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    CAMERA_PERMISSION_REQUEST
            );
        }
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED;
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider =
                        cameraProviderFuture.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis imageAnalysis =
                        new ImageAnalysis.Builder()
                                .setBackpressureStrategy(
                                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                                )
                                .build();

                imageAnalysis.setAnalyzer(
                        cameraExecutor, this::processImage
                );

                CameraSelector cameraSelector =
                        CameraSelector.DEFAULT_BACK_CAMERA;

                cameraProvider.unbindAll();

                camera = cameraProvider.bindToLifecycle(
                        this,
                        cameraSelector,
                        preview,
                        imageAnalysis
                );

            } catch (Exception e) {
                Toast.makeText(
                        this,
                        "Camera could not start: " + e.getMessage(),
                        Toast.LENGTH_LONG
                ).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void processImage(@NonNull ImageProxy imageProxy) {
        if (scanLocked.get()) {
            imageProxy.close();
            return;
        }

        android.media.Image mediaImage = imageProxy.getImage();

        if (mediaImage == null) {
            imageProxy.close();
            return;
        }

        InputImage image = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.getImageInfo().getRotationDegrees()
        );

        qrScanner.process(image)
                .addOnSuccessListener(barcodes -> {
                    if (scanLocked.get()) return;

                    for (Barcode barcode : barcodes) {
                        String value = barcode.getRawValue();

                        if (value != null
                                && !value.trim().isEmpty()
                                && scanLocked.compareAndSet(false, true)) {

                            scannedData = value;

                            runOnUiThread(() ->
                                    resultText.setText(value)
                            );

                            break;
                        }
                    }
                })
                .addOnFailureListener(e -> {
                    // Temporary frame errors are ignored.
                })
                .addOnCompleteListener(task -> imageProxy.close());
    }

    private void toggleTorch() {
        if (camera == null
                || !camera.getCameraInfo().hasFlashUnit()) {

            Toast.makeText(
                    this,
                    "Flashlight not available",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        torchEnabled = !torchEnabled;

        camera.getCameraControl().enableTorch(torchEnabled);

        torchButton.setText(
                torchEnabled ? "Flash ON" : "Flash OFF"
        );
    }

    private void copyResult() {
        if (scannedData.isEmpty()) {
            Toast.makeText(
                    this,
                    "No QR data to copy",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(
                        Context.CLIPBOARD_SERVICE
                );

        clipboard.setPrimaryClip(
                ClipData.newPlainText("QR Data", scannedData)
        );

        Toast.makeText(
                this,
                "QR data copied",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void shareResult() {
        if (scannedData.isEmpty()) {
            Toast.makeText(
                    this,
                    "No QR data to share",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, scannedData);

        startActivity(
                Intent.createChooser(intent, "Share QR Data")
        );
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults) {

        super.onRequestPermissionsResult(
                requestCode, permissions, grantResults
        );

        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {

                startCamera();

            } else {
                Toast.makeText(
                        this,
                        "Camera permission is required to scan QR codes",
                        Toast.LENGTH_LONG
                ).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }

        if (qrScanner != null) {
            qrScanner.close();
        }
    }
}
