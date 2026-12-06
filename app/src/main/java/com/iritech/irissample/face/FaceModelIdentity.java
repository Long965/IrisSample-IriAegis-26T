
package com.iritech.irissample.face;

/**
 * Quản lý định danh các model nhận diện khuôn mặt.
 * Không sử dụng embedding giữa các model khác nhau.
 */
public final class FaceModelIdentity {

    private FaceModelIdentity() {
        // Không cho phép khởi tạo
    }

    // MobileFaceNet cũ - 192D
    public static final String MOBILEFACENET_192 =
            "mobilefacenet_192";

    // ArcFace R50 - 512D
    public static final String ARCFACE_R50_512 =
            "arcface_r50_512";

    // ArcFace MBF - 512D
    public static final String ARCFACE_MBF_512 =
            "arcface_mbf_512";

    // MBF ONNX model
    public static final String MBF_MODEL_FILE =
            "w600k_mbf.onnx";

    public static final int MBF_EMBEDDING_DIMENSION = 512;

    public static final int MBF_IMAGE_SIZE = 112;

    public static final String MBF_INPUT_NAME =
            "input.1";

    public static final String MBF_OUTPUT_NAME =
            "516";
}
