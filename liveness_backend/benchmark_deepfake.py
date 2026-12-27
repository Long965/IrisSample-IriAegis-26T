"""
Script benchmark so sánh thời gian xử lý TRƯỚC và SAU khi tích hợp Deepfake 6ch (ONNX)
với MiniVision Anti-Spoofing (TFLite) 

Cách chạy:
    cd e:\HKDN\hkdn_007\IrisSample-IriAegis-26T\liveness_backend
    python benchmark_deepfake.py --runs 30 --frames 12
"""

import argparse
import asyncio
import logging
import os
import statistics
import time
from typing import List, Tuple

import cv2
import numpy as np

from core.deepfake_onnx import DeepfakeOnnxHelper
from core.tflite_models import AntiSpoofHelper

# Tắt log INFO từng frame để bảng benchmark in ra:
logging.basicConfig(level=logging.WARNING)

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
ANTISPOOF_PATH = os.path.join(BASE_DIR, "models", "minivision_anti_spoof.tflite")
DEEPFAKE_MODEL_PATH = os.path.join(BASE_DIR, "models", "deepfake_6ch.onnx")
DEEPFAKE_CONFIG_PATH = os.path.join(BASE_DIR, "models", "deploy_config.json")


def build_sample_frames(num_frames: int, width: int = 640, height: int = 480) -> List[np.ndarray]:

    # Tạo chuỗi frame 640x480 giả lập chuyển động nhẹ (như 12 frame webcam lúc lắc đầu)
    rng = np.random.default_rng(42)
    base = rng.integers(40, 215, size=(height, width, 3), dtype=np.uint8)
    frames = []

    for i in range(num_frames):
        # Dịch chuyển nhẹ vài pixel để mô phỏng chuyển động thật giữa các frame
        shifted = np.roll(base, shift=i * 2, axis=1)
        frames.append(np.ascontiguousarray(shifted))
    return frames


def summarize(samples_ms: List[float]) -> Tuple[float, float, float, float, float]:
    ordered = sorted(samples_ms)
    mean_v = statistics.mean(ordered)
    median_v = statistics.median(ordered)
    p95_idx = min(len(ordered) - 1, int(round(0.95 * (len(ordered) - 1))))
    p95_v = ordered[p95_idx]
    return mean_v, median_v, p95_v, ordered[0], ordered[-1]


async def run_benchmark(runs: int, num_frames: int, warmup: int) -> None:
    anti_spoof = AntiSpoofHelper(ANTISPOOF_PATH)
    deepfake = DeepfakeOnnxHelper(DEEPFAKE_MODEL_PATH, DEEPFAKE_CONFIG_PATH)

    if not anti_spoof.is_model_loaded or not deepfake.is_model_loaded:
        print(
            f"Thiếu model! anti_spoof_loaded={anti_spoof.is_model_loaded},"f"deepfake_loaded={deepfake.is_model_loaded}")
        return

    frames = build_sample_frames(num_frames)
    bbox = (0.25, 0.20, 0.50, 0.60)
    # Mô phỏng crop 2.7x cho MiniVision (80x80 sẽ được resize bên trong classify_face)
    crop_2_7x = frames[0][40:440, 120:520]

    # Warmup để ổn định JIT/cache CPU trước khi đo
    for _ in range(warmup):
        anti_spoof.classify_face(crop_2_7x)
        deepfake.evaluate_sequence(frames, bbox, pair_gap=1)

    t_before_mv: List[float] = []
    t_only_df: List[float] = []
    t_after_seq: List[float] = []
    t_after_par: List[float] = []

    for _ in range(runs):
        # 1. Trước tích hợp - chỉ MiniVision
        t0 = time.perf_counter()
        anti_spoof.classify_face(crop_2_7x)
        t_before_mv.append((time.perf_counter() - t0) * 1000.0)

        # 2. Chỉ Deepfake 6ch (num_frames ảnh -> num_frames - 1 cặp)
        t0 = time.perf_counter()
        deepfake.evaluate_sequence(frames, bbox, pair_gap=1)
        t_only_df.append((time.perf_counter() - t0) * 1000.0)

        # 3. Sau tích hợp (chạy tuần tự)
        t0 = time.perf_counter()
        anti_spoof.classify_face(crop_2_7x)
        deepfake.evaluate_sequence(frames, bbox, pair_gap=1)
        t_after_seq.append((time.perf_counter() - t0) * 1000.0)

        # 4. Sau tích hợp (chạy song song như main.py: asyncio.gather + to_thread)
        t0 = time.perf_counter()
        await asyncio.gather(
            asyncio.to_thread(anti_spoof.classify_face, crop_2_7x),
            asyncio.to_thread(deepfake.evaluate_sequence, frames, bbox, 1),
        )
        t_after_par.append((time.perf_counter() - t0) * 1000.0)

    rows = [
        ("Trước tích hợp (chỉ MiniVision TFLite)", t_before_mv),
        (f"Chỉ Deepfake 6ch ONNX ({num_frames} frame = {num_frames - 1} cặp)", t_only_df),
        ("Sau tích hợp — Tuần tự (MiniVision + Deepfake)", t_after_seq),
        ("Sau tích hợp — Song song (asyncio.gather)", t_after_par),
    ]

    print(f"\n=== BENCHMARK THỜI GIAN XỬ LÝ AI ({runs} lượt chạy, warmup={warmup}, {num_frames} frames) ===\n")
    print("| Kịch bản | Mean (ms) | Median (ms) | P95 (ms) | Min (ms) | Max (ms) |")
    print("| :--- | ---: | ---: | ---: | ---: | ---: |")
    stats_map = {}
    for label, data in rows:
        m, med, p95, mn, mx = summarize(data)
        stats_map[label] = m
        print(f"| {label} | {m:.2f} | {med:.2f} | {p95:.2f} | {mn:.2f} | {mx:.2f} |")

    mv_mean = statistics.mean(t_before_mv)
    seq_mean = statistics.mean(t_after_seq)
    par_mean = statistics.mean(t_after_par)
    print("\n--- Tóm tắt so sánh ---")
    print(f"- Chênh lệch Trước vs Sau (song song): +{par_mean - mv_mean:.2f} ms")
    print(f"- Tiết kiệm khi chạy song song so với tuần tự: {seq_mean - par_mean:.2f} ms ({(1 - par_mean / seq_mean) * 100:.1f}%)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Benchmark MiniVision vs Deepfake 6ch ONNX")
    parser.add_argument("--runs", type=int, default=30, help="Số lượt lặp đo (mặc định: 30)")
    parser.add_argument("--frames", type=int, default=12, help="Số frame chuỗi Deepfake (mặc định: 12)")
    parser.add_argument("--warmup", type=int, default=3, help="Số lượt warmup (mặc định: 3)")
    args = parser.parse_args()
    asyncio.run(run_benchmark(args.runs, args.frames, args.warmup))
