#pragma once

#include <string>

namespace musicspeed {

struct AnalysisResult {
    float bpm = 0.0f;
    float bpmConfidence = 0.0f;     // 0.0 .. 1.0
    float beatOffsetSeconds = 0.0f;
    int keyIndex = -1;              // 0..11 (C..B), -1 = unknown
    bool isMinor = false;
    float keyConfidence = 0.0f;     // 0.0 .. 1.0
    float a4TuningHz = 440.0f;      // Estimated tuning center
};

class AudioAnalyzer {
public:
    // Analyzes interleaved stereo PCM (44.1kHz or arbitrary sampleRate) up to ~90s window
    static AnalysisResult analyze(const float* stereoPcm, int numFrames, int sampleRate);
};

} // namespace musicspeed
