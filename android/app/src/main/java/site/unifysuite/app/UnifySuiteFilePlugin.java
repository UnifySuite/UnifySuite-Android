package site.unifysuite.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

@CapacitorPlugin(name = "UnifySuiteFile")
public class UnifySuiteFilePlugin extends Plugin {

    @PluginMethod
    public void saveFile(PluginCall call) {
        String base64Data = call.getString("base64Data");
        String fileName = sanitizeFileName(call.getString("fileName"));
        String mimeType = resolveMimeType(call.getString("mimeType"), fileName);

        if (base64Data == null || base64Data.isEmpty()) {
            call.reject("Missing base64Data");
            return;
        }

        byte[] bytes;
        try {
            bytes = decodeBase64(base64Data);
        } catch (IllegalArgumentException e) {
            call.reject("Invalid base64Data", e);
            return;
        }

        try {
            String savedLocation;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                savedLocation = saveToMediaStoreDownloads(bytes, fileName, mimeType);
            } else {
                savedLocation = saveToLegacyDownloads(bytes, fileName, mimeType);
            }

            final String toastText = "Guardado en Descargas/UnifySuite: " + fileName;
            getActivity().runOnUiThread(() ->
                Toast.makeText(getContext(), toastText, Toast.LENGTH_SHORT).show()
            );

            JSObject result = new JSObject();
            result.put("fileName", fileName);
            result.put("location", savedLocation);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Failed to save file: " + e.getMessage(), e);
        }
    }

    @PluginMethod
    public void shareFile(PluginCall call) {
        String base64Data = call.getString("base64Data");
        String fileName = sanitizeFileName(call.getString("fileName"));
        String mimeType = resolveMimeType(call.getString("mimeType"), fileName);
        String title = call.getString("title", fileName);
        String text = call.getString("text", "");

        if (base64Data == null || base64Data.isEmpty()) {
            call.reject("Missing base64Data");
            return;
        }

        byte[] bytes;
        try {
            bytes = decodeBase64(base64Data);
        } catch (IllegalArgumentException e) {
            call.reject("Invalid base64Data", e);
            return;
        }

        try {
            File shareDir = new File(getContext().getCacheDir(), "shared_exports");
            if (!shareDir.exists() && !shareDir.mkdirs()) {
                throw new IOException("Could not create share cache directory");
            }

            File outFile = new File(shareDir, fileName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(bytes);
                fos.flush();
            }

            String authority = getContext().getPackageName() + ".fileprovider";
            Uri contentUri = FileProvider.getUriForFile(getContext(), authority, outFile);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mimeType);
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            if (title != null && !title.isEmpty()) {
                shareIntent.putExtra(Intent.EXTRA_SUBJECT, title);
            }
            if (text != null && !text.isEmpty()) {
                shareIntent.putExtra(Intent.EXTRA_TEXT, text);
            }
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(shareIntent, title != null && !title.isEmpty() ? title : "Share");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getActivity().runOnUiThread(() -> getActivity().startActivity(chooser));

            JSObject result = new JSObject();
            result.put("shared", true);
            result.put("uri", contentUri.toString());
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Failed to share file: " + e.getMessage(), e);
        }
    }

    private String saveToMediaStoreDownloads(byte[] bytes, String fileName, String mimeType) throws IOException {
        ContentResolver resolver = getContext().getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/UnifySuite");
        values.put(MediaStore.Downloads.IS_PENDING, 1);

        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri itemUri = resolver.insert(collection, values);
        if (itemUri == null) {
            throw new IOException("MediaStore insert returned null");
        }

        try (OutputStream out = resolver.openOutputStream(itemUri)) {
            if (out == null) {
                throw new IOException("Could not open MediaStore output stream");
            }
            out.write(bytes);
            out.flush();
        } catch (IOException e) {
            resolver.delete(itemUri, null, null);
            throw e;
        }

        values.clear();
        values.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(itemUri, values, null, null);
        return "Downloads/UnifySuite/" + fileName;
    }

    @SuppressWarnings("deprecation")
    private String saveToLegacyDownloads(byte[] bytes, String fileName, String mimeType) throws IOException {
        File publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File targetDir = new File(publicDownloads, "UnifySuite");
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            File appExternal = getContext().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (appExternal == null) {
                throw new IOException("No writable downloads directory available");
            }
            targetDir = new File(appExternal, "UnifySuite");
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw new IOException("Could not create app downloads directory");
            }
        }

        File outFile = resolveUniqueFile(targetDir, fileName);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(bytes);
            fos.flush();
        }

        MediaScannerConnection.scanFile(
            getContext(),
            new String[]{outFile.getAbsolutePath()},
            new String[]{mimeType},
            null
        );
        return outFile.getAbsolutePath();
    }

    private static File resolveUniqueFile(File dir, String fileName) {
        File candidate = new File(dir, fileName);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        int index = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + " (" + index + ")" + ext);
            index++;
        }
        return candidate;
    }

    private static byte[] decodeBase64(String base64Data) {
        int comma = base64Data.indexOf(',');
        String clean = comma >= 0 ? base64Data.substring(comma + 1) : base64Data;
        return Base64.decode(clean, Base64.DEFAULT);
    }

    private static String sanitizeFileName(String raw) {
        String name = (raw == null || raw.trim().isEmpty()) ? "UnifySuite_Export" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        return name;
    }

    private static String resolveMimeType(String provided, String fileName) {
        if (provided != null && !provided.trim().isEmpty()) {
            int semi = provided.indexOf(';');
            return (semi >= 0 ? provided.substring(0, semi) : provided).trim();
        }
        String ext = MimeTypeMap.getFileExtensionFromUrl(fileName);
        if (ext != null && !ext.isEmpty()) {
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase());
            if (mime != null) {
                return mime;
            }
        }
        return "application/octet-stream";
    }
}

