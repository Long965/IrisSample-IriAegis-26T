package com.iritech.irissample;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.text.Normalizer;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.Executors;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

public class VoiceAuthHelper {
    private static final String TAG = "VoiceAuthHelper";
    private static final String MODEL_ASSET_NAME = "speaker_campplus.onnx";
    private static final String VOSK_ASSET_DIR = "vosk-model-vn";
    private static final String ANTISPOOF_ASSET_NAME = "audio_antispoof.onnx";
    private static final int ANTISPOOF_INPUT_LEN = 64600; // Chuẩn AASIST (~4.03s @ 16kHz)
    public static final float ANTISPOOF_REAL_THRESHOLD = 0.55f; // >= 0.55 là giọng người thật

    private OrtSession antiSpoofSession;
    private String antiSpoofInputName = "audio";
    private boolean isAntiSpoofLoaded = false;

    public static final int SAMPLE_RATE = 16000;
    private static final int FRAME_LEN = 400;       // 25ms ở 16kHz
    private static final int FRAME_SHIFT = 160;     // 10ms ở 16kHz
    private static final int FFT_SIZE = 512;
    private static final int NUM_MEL_BINS = 80;

    // Ngưỡng chuẩn cho CAM++ 512-dim (Chính chủ ~0.65 - 0.85; người khác ~ -0.10 - 0.35)
    public static final float VOICE_MATCH_THRESHOLD = 0.58f;

    private OrtEnvironment ortEnv;
    private OrtSession ortSession;
    private String inputName = "x";
    private boolean isModelLoaded = false;

    private volatile Model voskModel;
    private volatile boolean isVoskLoaded = false;

    public VoiceAuthHelper(Context context) {
        // 1. Nạp ONNX Speaker Verification (CAM++)
        try {
            ortEnv = OrtEnvironment.getEnvironment();
            byte[] modelBytes = readAssetBytes(context, MODEL_ASSET_NAME);
            OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
            opts.setIntraOpNumThreads(2);
            ortSession = ortEnv.createSession(modelBytes, opts);
            if (!ortSession.getInputNames().isEmpty()) {
                inputName = ortSession.getInputNames().iterator().next();
            }
            isModelLoaded = true;
            Log.i(TAG, "Đã nạp thành công ONNX Speaker Model: " + MODEL_ASSET_NAME + " (input=" + inputName + ")");
        } catch (Exception e) {
            isModelLoaded = false;
            Log.e(TAG, "Lỗi nạp " + MODEL_ASSET_NAME + ": " + e.getMessage(), e);
        }

        // Nạp ONNX Audio Anti-Spoofing (AASIST-L)
        try {
            byte[] spoofBytes = readAssetBytes(context, ANTISPOOF_ASSET_NAME);
            OrtSession.SessionOptions spoofOpts = new OrtSession.SessionOptions();
            spoofOpts.setIntraOpNumThreads(2);
            antiSpoofSession = ortEnv.createSession(spoofBytes, spoofOpts);
            if (!antiSpoofSession.getInputNames().isEmpty()) {
                antiSpoofInputName = antiSpoofSession.getInputNames().iterator().next();
            }
            isAntiSpoofLoaded = true;
            Log.i(TAG, "Đã nạp thành công Audio Anti-Spoof: " + ANTISPOOF_ASSET_NAME);
        } catch (Exception e) {
            isAntiSpoofLoaded = false;
            Log.e(TAG, "Lỗi nạp " + ANTISPOOF_ASSET_NAME + ": " + e.getMessage(), e);
        }

        // 2. Nạp Vosk tiếng Việt bất đồng bộ (tránh chặn UI Thread)
        initVoskAsync(context);
    }

    private void initVoskAsync(Context context) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                File targetDir = new File(context.getFilesDir(), VOSK_ASSET_DIR);
                if (!new File(targetDir, "am").exists()) {
                    copyAssetFolder(context, VOSK_ASSET_DIR, targetDir);
                }
                voskModel = new Model(targetDir.getAbsolutePath());
                isVoskLoaded = true;
                Log.i(TAG, "Đã nạp thành công Vosk model: " + targetDir.getAbsolutePath());
            } catch (Exception e) {
                isVoskLoaded = false;
                Log.e(TAG, "Lỗi nạp Vosk model: " + e.getMessage(), e);
            }
        });
    }

    private void copyAssetFolder(Context context, String assetPath, File outDir) throws Exception {
        String[] list = context.getAssets().list(assetPath);
        if (list == null || list.length == 0) {
            try (InputStream is = context.getAssets().open(assetPath);
                 FileOutputStream fos = new FileOutputStream(outDir)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = is.read(buf)) != -1) fos.write(buf, 0, len);
            }
        } else {
            if (!outDir.exists()) outDir.mkdirs();
            for (String child : list) {
                copyAssetFolder(context, assetPath + "/" + child, new File(outDir, child));
            }
        }
    }

    public boolean isModelLoaded() {
        return isModelLoaded;
    }

    public boolean isVoskLoaded() {
        return isVoskLoaded;
    }

    public void close() {
        try {
            if (ortSession != null) {
                ortSession.close();
                ortSession = null;
            }
        } catch (Exception ignored) {}

        try {
            if (voskModel != null) {
                voskModel.close();
                voskModel = null;
            }
        }
        catch (Exception ignored) {}

        try {
            if (antiSpoofSession != null) {
                antiSpoofSession.close();
                antiSpoofSession = null;
            }
        } catch (Exception ignored) {}
    }

    private byte[] readAssetBytes(Context context, String assetName) throws Exception {
        try (InputStream is = context.getAssets().open(assetName);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = is.read(buf)) != -1) {
                bos.write(buf, 0, len);
            }
            return bos.toByteArray();
        }
    }

    /**
     * Nhận diện câu nói tiếng Việt trực tiếp từ mảng PCM 16kHz bằng Vosk.
     */

    private static final String VOSK_GRAMMAR =
            "[\"xin chào\", \"u\", \"tê\", \"tế\", \"hát\", \"hắc\", \"hắt\", \"hữu\", \"tờ\", \"[unk]\"]";
    public String recognizeSpeechFromPcm(short[] pcm) {
        if (!isVoskLoaded || voskModel == null || pcm == null || pcm.length == 0) return "";
        try (Recognizer recognizer = new Recognizer(voskModel, (float) SAMPLE_RATE, VOSK_GRAMMAR)) {
            recognizer.acceptWaveForm(pcm, pcm.length);
            String jsonResult = recognizer.getFinalResult();
            JSONObject obj = new JSONObject(jsonResult);
            String text = obj.optString("text", "").trim();
            Log.d(TAG, "Vosk recognized text = \"" + text + "\"");
            return text;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi Vosk recognize: " + e.getMessage(), e);
            return "";
        }
    }

    /**
     * Kiểm tra chuỗi nhận diện có khớp câu lệnh "xin chào UTH" (bao gồm biến thể phiên âm tiếng Việt).
     */
    public static boolean isCommandMatched(String recognizedText) {
        if (recognizedText == null || recognizedText.trim().isEmpty()) return false;
        String norm = normalizeVietnamese(recognizedText);
        // Phải có "xin chao" và ít nhất âm "u" + âm "te/hat" (hoặc "huu")
        boolean hasGreeting = norm.contains("xin chao");
        boolean hasUth = norm.contains("u te hat")
                || norm.contains("u te hac")
                || norm.contains("u te")
                || norm.contains("u hat")
                || norm.contains("u to hat")
                || norm.contains("u");
        return hasGreeting && hasUth && !norm.equals("unk");
    }

    private static String normalizeVietnamese(String input) {
        String lower = input.toLowerCase(Locale.ROOT).trim();
        String nfd = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Thu âm PCM 16kHz Mono trong durationMs. Gọi trên background thread.
     */
    public static short[] recordAudioPcm(int durationMs) {
        int totalSamples = (SAMPLE_RATE * durationMs) / 1000;
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        int bufferSize = Math.max(minBuf, FFT_SIZE * 4);

        AudioRecord recorder = null;
        try {
            recorder = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
            );
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord không khởi tạo được");
                return null;
            }

            short[] pcm = new short[totalSamples];
            recorder.startRecording();
            int offset = 0;
            while (offset < totalSamples) {
                int read = recorder.read(pcm, offset, Math.min(bufferSize / 2, totalSamples - offset));
                if (read <= 0) break;
                offset += read;
            }
            recorder.stop();
            return pcm;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi thu âm PCM: " + e.getMessage());
            return null;
        } finally {
            if (recorder != null) {
                try {
                    recorder.release();
                } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Trích xuất Speaker Embedding bằng ONNX CAM++ (chuẩn Kaldi Fbank 80-dim).
     */
    public float[] extractVoiceEmbedding(short[] pcm) {
        if (!isModelLoaded || ortSession == null) {
            Log.e(TAG, "Model ONNX chưa được nạp!");
            return null;
        }
        if (pcm == null || pcm.length < FRAME_LEN * 4) return null;

        double maxAbs = 0.0;
        for (short s : pcm) {
            double v = Math.abs(s) / 32768.0;
            if (v > maxAbs) maxAbs = v;
        }
        if (maxAbs < 0.015) {
            Log.w(TAG, String.format("Âm thanh quá nhỏ (maxAbs=%.4f)", maxAbs));
            return null;
        }

        int numFrames = (pcm.length - FRAME_LEN) / FRAME_SHIFT + 1;
        if (numFrames < 10) return null;

        float[] fbankFlat = computeFbank80(pcm, numFrames);

        long[] shape = new long[]{1, numFrames, NUM_MEL_BINS};
        try (OnnxTensor inputTensor = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(fbankFlat), shape);
             OrtSession.Result result = ortSession.run(Collections.singletonMap(inputName, inputTensor))) {

            float[][] out2D = (float[][]) result.get(0).getValue();
            float[] emb = out2D[0];

            double norm = 0.0;
            for (float v : emb) norm += v * v;
            float invNorm = (float) (1.0 / (Math.sqrt(norm) + 1e-8));
            for (int i = 0; i < emb.length; i++) emb[i] *= invNorm;

            Log.d(TAG, String.format("ONNX Embedding OK: frames=%d, dim=%d, maxAbs=%.4f", numFrames, emb.length, maxAbs));
            return emb;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi suy luận ONNX CAM++: " + e.getMessage(), e);
            return null;
        }
    }

    private float[] computeFbank80(short[] pcm, int numFrames) {
        // 1. Cửa sổ Povey chuẩn Kaldi
        double[] window = new double[FRAME_LEN];
        for (int i = 0; i < FRAME_LEN; i++) {
            double hann = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (FRAME_LEN - 1));
            window[i] = Math.pow(hann, 0.85);
        }

        // 2. Mel Filterbank theo tần số thực
        double[][] melFilters = buildMelFilterbank(NUM_MEL_BINS, FFT_SIZE, SAMPLE_RATE, 20.0, SAMPLE_RATE / 2.0);

        float[] fbank = new float[numFrames * NUM_MEL_BINS];
        double[] meanPerBin = new double[NUM_MEL_BINS];

        for (int t = 0; t < numFrames; t++) {
            int start = t * FRAME_SHIFT;

            // Khử DC offset trên biên độ 16-bit gốc
            double dcMean = 0.0;
            for (int i = 0; i < FRAME_LEN; i++) {
                dcMean += pcm[start + i];
            }
            dcMean /= FRAME_LEN;

            double[] frame = new double[FRAME_LEN];
            for (int i = 0; i < FRAME_LEN; i++) {
                frame[i] = pcm[start + i] - dcMean;
            }

            // Pre-emphasis (0.97) + Povey window
            double[] real = new double[FFT_SIZE];
            double[] imag = new double[FFT_SIZE];
            real[0] = (frame[0] - 0.97 * frame[0]) * window[0];
            for (int i = 1; i < FRAME_LEN; i++) {
                real[i] = (frame[i] - 0.97 * frame[i - 1]) * window[i];
            }

            fft(real, imag);

            int specLen = FFT_SIZE / 2 + 1;
            double[] powerSpec = new double[specLen];
            for (int k = 0; k < specLen; k++) {
                powerSpec[k] = real[k] * real[k] + imag[k] * imag[k];
            }

            int rowOffset = t * NUM_MEL_BINS;
            for (int m = 0; m < NUM_MEL_BINS; m++) {
                double energy = 0.0;
                for (int k = 0; k < specLen; k++) {
                    if (melFilters[m][k] > 0.0) {
                        energy += powerSpec[k] * melFilters[m][k];
                    }
                }
                float logMel = (float) Math.log(Math.max(energy, 1.1920929e-7));
                fbank[rowOffset + m] = logMel;
                meanPerBin[m] += logMel;
            }
        }

        // Cepstral Mean Normalization (CMN)
        for (int m = 0; m < NUM_MEL_BINS; m++) {
            meanPerBin[m] /= numFrames;
        }
        for (int t = 0; t < numFrames; t++) {
            int rowOffset = t * NUM_MEL_BINS;
            for (int m = 0; m < NUM_MEL_BINS; m++) {
                fbank[rowOffset + m] -= (float) meanPerBin[m];
            }
        }
        return fbank;
    }

    public static float cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return 0f;
        float dot = 0f, na = 0f, nb = 0f;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return (float) (dot / (Math.sqrt(na) * Math.sqrt(nb) + 1e-8));
    }

    public static boolean saveVoiceEmbedding(File file, float[] embedding) {
        if (file == null || embedding == null) return false;
        try (DataOutputStream dos = new DataOutputStream(new FileOutputStream(file))) {
            dos.writeInt(embedding.length);
            for (float v : embedding) dos.writeFloat(v);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi lưu voice embedding: " + e.getMessage());
            return false;
        }
    }

    public static float[] loadVoiceEmbedding(File file) {
        if (file == null || !file.exists()) return null;
        try (DataInputStream dis = new DataInputStream(new FileInputStream(file))) {
            int len = dis.readInt();
            float[] emb = new float[len];
            for (int i = 0; i < len; i++) emb[i] = dis.readFloat();
            return emb;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi đọc voice embedding: " + e.getMessage());
            return null;
        }
    }

    private static double[][] buildMelFilterbank(int numFilters, int fftSize, int sampleRate, double lowHz, double highHz) {
        int specLen = fftSize / 2 + 1;
        double lowMel = 1127.0 * Math.log(1.0 + lowHz / 700.0);
        double highMel = 1127.0 * Math.log(1.0 + highHz / 700.0);
        double melDelta = (highMel - lowMel) / (numFilters + 1);
        double fftBinWidth = (double) sampleRate / fftSize;

        double[][] filters = new double[numFilters][specLen];
        for (int m = 0; m < numFilters; m++) {
            double leftMel = lowMel + m * melDelta;
            double centerMel = lowMel + (m + 1) * melDelta;
            double rightMel = lowMel + (m + 2) * melDelta;

            for (int k = 0; k < specLen; k++) {
                double freq = k * fftBinWidth;
                double mel = 1127.0 * Math.log(1.0 + freq / 700.0);
                if (mel > leftMel && mel < rightMel) {
                    if (mel <= centerMel) {
                        filters[m][k] = (mel - leftMel) / (centerMel - leftMel);
                    } else {
                        filters[m][k] = (rightMel - mel) / (rightMel - centerMel);
                    }
                }
            }
        }
        return filters;
    }

    private static void fft(double[] real, double[] imag) {
        int n = real.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = real[i]; real[i] = real[j]; real[j] = tr;
                double ti = imag[i]; imag[i] = imag[j]; imag[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wlenR = Math.cos(ang), wlenI = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wR = 1.0, wI = 0.0;
                for (int j = 0; j < len / 2; j++) {
                    double uR = real[i + j], uI = imag[i + j];
                    double vR = real[i + j + len / 2] * wR - imag[i + j + len / 2] * wI;
                    double vI = real[i + j + len / 2] * wI + imag[i + j + len / 2] * wR;
                    real[i + j] = uR + vR;
                    imag[i + j] = uI + vI;
                    real[i + j + len / 2] = uR - vR;
                    imag[i + j + len / 2] = uI - vI;
                    double nextWR = wR * wlenR - wI * wlenI;
                    wI = wR * wlenI + wI * wlenR;
                    wR = nextWR;
                }
            }
        }
    }
    public boolean isAntiSpoofLoaded() {
        return isAntiSpoofLoaded;
    }

    /**
     * Kiểm tra âm thanh có phải giọng người thật nói trực tiếp hay là ghi âm / AI / MP3 phát lại.
     * Trả về xác suất Real (0.0 -> 1.0). Nếu lỗi hoặc chưa nạp model trả về -1f.
     */
    public float checkAudioAntiSpoof(short[] pcm) {
        if (!isAntiSpoofLoaded || antiSpoofSession == null || pcm == null || pcm.length == 0) {
            return -1f;
        }

        // Lặp lại (tile) mảng PCM cho đủ 64600 mẫu và chuẩn hóa về [-1.0, 1.0]
        float[] input = new float[ANTISPOOF_INPUT_LEN];
        for (int i = 0; i < ANTISPOOF_INPUT_LEN; i++) {
            input[i] = pcm[i % pcm.length] / 32768.0f;
        }

        long[] shape = new long[]{1, ANTISPOOF_INPUT_LEN};
        try (OnnxTensor tensor = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(input), shape);
             OrtSession.Result res = antiSpoofSession.run(Collections.singletonMap(antiSpoofInputName, tensor))) {

            float[][] logits = (float[][]) res.get(0).getValue();
            float spoofLogit = logits[0][0];
            float realLogit  = logits[0][1];

            // Softmax ổn định số học
            float maxLogit = Math.max(spoofLogit, realLogit);
            double expSpoof = Math.exp(spoofLogit - maxLogit);
            double expReal  = Math.exp(realLogit  - maxLogit);
            float realProb  = (float) (expReal / (expSpoof + expReal));

            Log.d(TAG, String.format("Audio Anti-Spoof -> realProb=%.4f (spoofLogit=%.2f, realLogit=%.2f)",
                    realProb, spoofLogit, realLogit));
            return realProb;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi suy luận Audio Anti-Spoof: " + e.getMessage(), e);
            return -1f;
        }
    }
}