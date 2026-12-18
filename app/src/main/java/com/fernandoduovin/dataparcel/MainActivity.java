package com.fernandoduovin.dataparcel;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private TextRecognizer textRecognizer;
    private ExecutorService executor;

    private String pendingScanTarget = "top";
    private String pendingPhotoTarget = "top";
    private String pendingCameraAction = "";
    private Uri currentCameraUri = null;
    private ValueCallback<Uri[]> filePathCallback = null;

    private ActivityResultLauncher<String> cameraPermissionLauncher;
    private ActivityResultLauncher<ScanOptions> barcodeLauncher;
    private ActivityResultLauncher<Uri> takePictureLauncher;
    private ActivityResultLauncher<Intent> pickGalleryLauncher;
    private ActivityResultLauncher<Intent> webFileChooserLauncher;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        executor = Executors.newFixedThreadPool(3);
        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        registerLaunchers();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setTextZoom(100);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                callJs("window.onNativeReady && window.onNativeReady(" + isNetworkAvailable() + ")");
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }

            @Override
            public boolean onShowFileChooser(WebView wv, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/*");
                webFileChooserLauncher.launch(Intent.createChooser(intent, "Pilih Gambar"));
                return true;
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript("window.handleAndroidBack ? window.handleAndroidBack() : false", value -> {
                    if (!"true".equals(value)) {
                        if (webView.canGoBack()) {
                            webView.goBack();
                        } else {
                            finish();
                        }
                    }
                });
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void registerLaunchers() {
        cameraPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        if ("scan".equals(pendingCameraAction)) {
                            launchBarcodeScannerNow();
                        } else if ("photo".equals(pendingCameraAction)) {
                            launchCameraCaptureNow();
                        }
                    } else {
                        toast("Izin kamera diperlukan untuk scan barcode / foto AWB.");
                        callJs("window.showToast && window.showToast('Izin kamera ditolak', 'error')");
                    }
                }
        );

        barcodeLauncher = registerForActivityResult(new ScanContract(), result -> {
            if (result.getContents() != null) {
                String scanned = result.getContents().trim();
                callJs("window.onNativeBarcodeResult && window.onNativeBarcodeResult("
                        + JSONObject.quote(pendingScanTarget) + ","
                        + JSONObject.quote(scanned) + ")");
            }
        });

        takePictureLauncher = registerForActivityResult(
                new ActivityResultContracts.TakePicture(),
                success -> {
                    if (success && currentCameraUri != null) {
                        processPickedImageUri(currentCameraUri, pendingPhotoTarget);
                    }
                }
        );

        pickGalleryLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            processPickedImageUri(uri, pendingPhotoTarget);
                        }
                    }
                }
        );

        webFileChooserLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (filePathCallback == null) return;
                    Uri[] results = null;
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                        results = new Uri[]{result.getData().getData()};
                    }
                    filePathCallback.onReceiveValue(results);
                    filePathCallback = null;
                }
        );
    }

    private void launchBarcodeScannerNow() {
        ScanOptions options = new ScanOptions();
        options.setPrompt("Arahkan kamera ke QR / Barcode AWB");
        options.setBeepEnabled(true);
        options.setOrientationLocked(true);
        options.setBarcodeImageEnabled(false);
        options.setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES);
        barcodeLauncher.launch(options);
    }

    private void launchCameraCaptureNow() {
        try {
            File photoFile = new File(getCacheDir(), "ocr_capture_" + System.currentTimeMillis() + ".jpg");
            currentCameraUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    photoFile
            );
            takePictureLauncher.launch(currentCameraUri);
        } catch (Exception e) {
            toast("Gagal membuka kamera: " + e.getMessage());
        }
    }

    private void processPickedImageUri(Uri uri, String target) {
        executor.execute(() -> {
            try {
                Bitmap bitmap = decodeSampledAndRotatedBitmap(uri, 1600);
                if (bitmap == null) {
                    callJs("window.showToast && window.showToast('Gagal membaca foto', 'error')");
                    return;
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, baos);
                String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                bitmap.recycle();

                callJs("window.onNativePhotoPicked && window.onNativePhotoPicked("
                        + JSONObject.quote(target) + ","
                        + JSONObject.quote(dataUrl) + ")");
            } catch (Exception e) {
                callJs("window.showToast && window.showToast(" + JSONObject.quote("Error foto: " + e.getMessage()) + ", 'error')");
            }
        });
    }

    private Bitmap decodeSampledAndRotatedBitmap(Uri uri, int maxDim) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(is, null, bounds);
        }

        int sampleSize = 1;
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        while (w / sampleSize > maxDim || h / sampleSize > maxDim) {
            sampleSize *= 2;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize;
        Bitmap decoded;
        try (InputStream is2 = getContentResolver().openInputStream(uri)) {
            decoded = BitmapFactory.decodeStream(is2, null, opts);
        }
        if (decoded == null) return null;

        int rotation = 0;
        try (InputStream exifStream = getContentResolver().openInputStream(uri)) {
            if (exifStream != null) {
                ExifInterface exif = new ExifInterface(exifStream);
                int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rotation = 90;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rotation = 180;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rotation = 270;
            }
        } catch (Exception ignored) {}

        if (rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
            decoded.recycle();
            return rotated;
        }
        return decoded;
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && (
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            );
        } catch (Exception e) {
            return false;
        }
    }

    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private void executeHttp(String callbackId, String urlStr, String method, String jsonBody) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String currentUrl = urlStr;
                String currentMethod = method;
                String currentBody = jsonBody;
                int responseCode = 0;
                String body = "";

                for (int hop = 0; hop < 6; hop++) {
                    URL url = new URL(currentUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(25000);
                    conn.setRequestMethod(currentMethod);
                    conn.setRequestProperty("Accept", "application/json, text/plain, */*");

                    if ("POST".equals(currentMethod) && currentBody != null) {
                        conn.setDoOutput(true);
                        conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                        byte[] payload = currentBody.getBytes(StandardCharsets.UTF_8);
                        conn.setFixedLengthStreamingMode(payload.length);
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(payload);
                            os.flush();
                        }
                    }

                    responseCode = conn.getResponseCode();
                    if (responseCode == 301 || responseCode == 302 || responseCode == 303 || responseCode == 307 || responseCode == 308) {
                        String location = conn.getHeaderField("Location");
                        conn.disconnect();
                        conn = null;
                        if (location == null || location.isEmpty()) {
                            break;
                        }
                        currentUrl = location;
                        // Google Apps Script returns 302 on POST to echo GET endpoint
                        if (responseCode == 301 || responseCode == 302 || responseCode == 303) {
                            currentMethod = "GET";
                            currentBody = null;
                        }
                        continue;
                    }

                    InputStream is = responseCode >= 200 && responseCode < 400 ? conn.getInputStream() : conn.getErrorStream();
                    body = readStream(is);
                    break;
                }

                boolean looksLikeHtml = body.trim().toLowerCase().startsWith("<!doctype html")
                        || body.trim().toLowerCase().startsWith("<html");
                if (looksLikeHtml) {
                    callJs("window.onNativeHttpResult && window.onNativeHttpResult("
                            + JSONObject.quote(callbackId) + ", false, " + responseCode + ", "
                            + JSONObject.quote("Akses Web App ditolak / masih meminta login Google. Pastikan saat Deploy Apps Script pilih akses 'Siapa saja (Anyone)' dan URL berakhiran /exec.") + ")");
                    return;
                }

                boolean ok = responseCode >= 200 && responseCode < 300;
                callJs("window.onNativeHttpResult && window.onNativeHttpResult("
                        + JSONObject.quote(callbackId) + ", " + ok + ", " + responseCode + ", "
                        + JSONObject.quote(body) + ")");
            } catch (Exception e) {
                callJs("window.onNativeHttpResult && window.onNativeHttpResult("
                        + JSONObject.quote(callbackId) + ", false, 0, "
                        + JSONObject.quote(e.getMessage() != null ? e.getMessage() : "Koneksi gagal") + ")");
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void callJs(String script) {
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(script, null);
            }
        });
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }

    private class AndroidBridge {

        @JavascriptInterface
        public boolean isOnline() {
            return isNetworkAvailable();
        }

        @JavascriptInterface
        public void startBarcodeScan(String target) {
            pendingScanTarget = target == null ? "top" : target;
            runOnUiThread(() -> {
                if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    launchBarcodeScannerNow();
                } else {
                    pendingCameraAction = "scan";
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                }
            });
        }

        @JavascriptInterface
        public void openPhotoPicker(String target, String mode) {
            pendingPhotoTarget = target == null ? "top" : target;
            runOnUiThread(() -> {
                if ("camera".equals(mode)) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        launchCameraCaptureNow();
                    } else {
                        pendingCameraAction = "photo";
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                    }
                } else {
                    Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("image/*");
                    pickGalleryLauncher.launch(Intent.createChooser(intent, "Pilih Foto AWB"));
                }
            });
        }

        @JavascriptInterface
        public void recognizeTextFromBase64(String dataUrl, String target) {
            executor.execute(() -> {
                try {
                    String pureBase64 = dataUrl;
                    int commaIdx = dataUrl.indexOf(',');
                    if (commaIdx >= 0) pureBase64 = dataUrl.substring(commaIdx + 1);
                    byte[] bytes = Base64.decode(pureBase64, Base64.DEFAULT);
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bitmap == null) {
                        JSONObject err = new JSONObject();
                        err.put("ok", false);
                        err.put("error", "Gambar hasil crop tidak valid.");
                        callJs("window.onNativeOcrResult && window.onNativeOcrResult("
                                + JSONObject.quote(target) + "," + JSONObject.quote(err.toString()) + ")");
                        return;
                    }

                    InputImage image = InputImage.fromBitmap(bitmap, 0);
                    textRecognizer.process(image)
                            .addOnSuccessListener(visionText -> {
                                try {
                                    String raw = visionText.getText() == null ? "" : visionText.getText().trim();
                                    Set<String> digitCandidates = new LinkedHashSet<>();

                                    // Extract contiguous digit sequences (allowing space/dash separators inside AWB)
                                    Pattern p = Pattern.compile("[0-9][0-9\\s\\-]{4,}[0-9]");
                                    Matcher m = p.matcher(raw);
                                    while (m.find()) {
                                        String digits = m.group().replaceAll("[^0-9]", "");
                                        if (digits.length() >= 5) {
                                            digitCandidates.add(digits);
                                        }
                                    }

                                    // Also extract all digits combined if user cropped strictly around one number
                                    String allDigits = raw.replaceAll("[^0-9]", "");
                                    if (allDigits.length() >= 5) {
                                        digitCandidates.add(allDigits);
                                    }

                                    // Sort longest first
                                    List<String> sorted = new ArrayList<>(digitCandidates);
                                    sorted.sort((a, b) -> Integer.compare(b.length(), a.length()));

                                    JSONObject res = new JSONObject();
                                    res.put("ok", true);
                                    res.put("rawText", raw);
                                    res.put("digitsOnly", allDigits);
                                    res.put("candidates", new JSONArray(sorted));

                                    callJs("window.onNativeOcrResult && window.onNativeOcrResult("
                                            + JSONObject.quote(target) + "," + JSONObject.quote(res.toString()) + ")");
                                } catch (Exception ex) {
                                    callJs("window.showToast && window.showToast('Gagal memproses hasil OCR', 'error')");
                                } finally {
                                    bitmap.recycle();
                                }
                            })
                            .addOnFailureListener(e -> {
                                try {
                                    JSONObject err = new JSONObject();
                                    err.put("ok", false);
                                    err.put("error", e.getMessage() != null ? e.getMessage() : "OCR gagal membaca teks");
                                    callJs("window.onNativeOcrResult && window.onNativeOcrResult("
                                            + JSONObject.quote(target) + "," + JSONObject.quote(err.toString()) + ")");
                                } catch (Exception ignored) {}
                                bitmap.recycle();
                            });
                } catch (Exception e) {
                    try {
                        JSONObject err = new JSONObject();
                        err.put("ok", false);
                        err.put("error", e.getMessage() != null ? e.getMessage() : "Gagal dekode foto");
                        callJs("window.onNativeOcrResult && window.onNativeOcrResult("
                                + JSONObject.quote(target) + "," + JSONObject.quote(err.toString()) + ")");
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void httpPostJson(String callbackId, String urlString, String jsonBody) {
            executeHttp(callbackId, urlString, "POST", jsonBody);
        }

        @JavascriptInterface
        public void httpGet(String callbackId, String urlString) {
            executeHttp(callbackId, urlString, "GET", null);
        }

        @JavascriptInterface
        public void savePngAndShare(String dataUrl, String filename, boolean shareToWhatsapp) {
            executor.execute(() -> {
                try {
                    String pureBase64 = dataUrl;
                    int commaIdx = dataUrl.indexOf(',');
                    if (commaIdx >= 0) pureBase64 = dataUrl.substring(commaIdx + 1);
                    byte[] bytes = Base64.decode(pureBase64, Base64.DEFAULT);

                    String safeName = (filename == null || filename.isEmpty())
                            ? "SerahTerima_" + System.currentTimeMillis() + ".png"
                            : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
                    if (!safeName.toLowerCase().endsWith(".png")) safeName += ".png";

                    // Save to Gallery
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.Images.Media.DISPLAY_NAME, safeName);
                        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/DataParcel");
                        ContentResolver resolver = getContentResolver();
                        Uri savedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                        if (savedUri != null) {
                            try (OutputStream out = resolver.openOutputStream(savedUri)) {
                                if (out != null) out.write(bytes);
                            }
                        }
                    } else {
                        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "DataParcel");
                        if (!dir.exists()) dir.mkdirs();
                        File f = new File(dir, safeName);
                        try (FileOutputStream fos = new FileOutputStream(f)) {
                            fos.write(bytes);
                        }
                    }

                    if (shareToWhatsapp) {
                        File cacheFile = new File(getCacheDir(), safeName);
                        try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                            fos.write(bytes);
                        }
                        Uri shareUri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", cacheFile);
                        runOnUiThread(() -> {
                            Intent shareIntent = new Intent(Intent.ACTION_SEND);
                            shareIntent.setType("image/png");
                            shareIntent.putExtra(Intent.EXTRA_STREAM, shareUri);
                            shareIntent.putExtra(Intent.EXTRA_TEXT, "Form Serah Terima Parcel - " + safeName.replace(".png", ""));
                            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                            PackageManager pm = getPackageManager();
                            try {
                                pm.getPackageInfo("com.whatsapp", 0);
                                shareIntent.setPackage("com.whatsapp");
                                startActivity(shareIntent);
                            } catch (Exception e1) {
                                try {
                                    pm.getPackageInfo("com.whatsapp.w4b", 0);
                                    shareIntent.setPackage("com.whatsapp.w4b");
                                    startActivity(shareIntent);
                                } catch (Exception e2) {
                                    startActivity(Intent.createChooser(shareIntent, "Kirim Form Serah Terima"));
                                }
                            }
                        });
                    } else {
                        callJs("window.showToast && window.showToast('Disimpan ke Galeri (Pictures/DataParcel)', 'success')");
                    }
                } catch (Exception e) {
                    callJs("window.showToast && window.showToast(" + JSONObject.quote("Gagal simpan gambar: " + e.getMessage()) + ", 'error')");
                }
            });
        }

        @JavascriptInterface
        public void setThemeMode(boolean isDark) {
            runOnUiThread(() -> {
                int bg = isDark ? Color.parseColor("#111318") : Color.parseColor("#FFFFFF");
                getWindow().setStatusBarColor(bg);
                getWindow().setNavigationBarColor(bg);
                View decor = getWindow().getDecorView();
                WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), decor);
                controller.setAppearanceLightStatusBars(!isDark);
                controller.setAppearanceLightNavigationBars(!isDark);
            });
        }

        @JavascriptInterface
        public void copyToClipboard(String text) {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("DataParcel", text));
                    Toast.makeText(MainActivity.this, "Berhasil disalin!", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(i);
                } catch (Exception e) {
                    toast("Tidak bisa membuka tautan.");
                }
            });
        }
    }

    @Override
    protected void onDestroy() {
        if (textRecognizer != null) {
            textRecognizer.close();
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
