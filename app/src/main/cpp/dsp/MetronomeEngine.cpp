#include "MetronomeEngine.h"
#include "FftUtils.h"
#include <algorithm>
#include <cmath>

namespace musicspeed {

void MetronomeEngine::prepare(double sampleRate) {
    sampleRate_ = std::max(8000.0, sampleRate);
    reset();
}

void MetronomeEngine::reset() {
    sampleCounter_ = 0.0;
    currentBeatInBar_ = 0;
    remainingCountInBeats_ = 0;
    clickSamplesRemaining_ = 0;
    clickPhase_ = 0.0;
}

void MetronomeEngine::setEnabled(bool enabled) {
    if (enabled && !enabled_) {
        sampleCounter_ = 0.0;
        currentBeatInBar_ = 0;
        triggerClick(true);
    }
    enabled_ = enabled;
}

void MetronomeEngine::setBpm(float bpm) {
    bpm_ = clampf(bpm, 20.0f, 400.0f);
}

void MetronomeEngine::setVolume(float volume) {
    volume_ = clampf(volume, 0.0f, 1.5f);
}

void MetronomeEngine::setTimeSignature(int beatsPerBar) {
    beatsPerBar_ = std::max(1, std::min(12, beatsPerBar));
    if (currentBeatInBar_ >= beatsPerBar_) currentBeatInBar_ = 0;
}

void MetronomeEngine::setClickSound(int soundType) {
    if (soundType >= 0 && soundType <= 3) {
        soundType_ = static_cast<ClickSoundType>(soundType);
    }
}

void MetronomeEngine::setCountInBars(int bars) {
    countInBars_ = std::max(0, std::min(4, bars));
}

void MetronomeEngine::triggerCountIn() {
    remainingCountInBeats_ = countInBars_ * beatsPerBar_;
    sampleCounter_ = 0.0;
    currentBeatInBar_ = 0;
    if (remainingCountInBeats_ > 0) {
        triggerClick(true);
    }
}

void MetronomeEngine::triggerClick(bool accented) {
    clickAccented_ = accented;
    clickTotalSamples_ = static_cast<int>(sampleRate_ * 0.032); // 32ms crisp click
    clickSamplesRemaining_ = clickTotalSamples_;
    clickPhase_ = 0.0;

    switch (soundType_) {
        case ClickSoundType::WOODBLOCK:
            clickFreq_ = accented ? 1320.0 : 880.0;
            break;
        case ClickSoundType::DIGITAL_BEEP:
            clickFreq_ = accented ? 1760.0 : 1046.5;
            break;
        case ClickSoundType::RIMSHOT:
            clickFreq_ = accented ? 780.0 : 540.0;
            break;
        case ClickSoundType::HIHAT:
            clickFreq_ = accented ? 4800.0 : 3600.0;
            break;
    }
}

void MetronomeEngine::processAndMix(float* stereoBuffer, int numFrames) {
    if (!stereoBuffer || numFrames <= 0) return;
    if (!enabled_ && remainingCountInBeats_ <= 0 && clickSamplesRemaining_ <= 0) return;

    const double samplesPerBeat = (60.0 / static_cast<double>(bpm_)) * sampleRate_;

    for (int i = 0; i < numFrames; ++i) {
        if (enabled_ || remainingCountInBeats_ > 0) {
            sampleCounter_ += 1.0;
            if (sampleCounter_ >= samplesPerBeat) {
                sampleCounter_ -= samplesPerBeat;
                currentBeatInBar_ = (currentBeatInBar_ + 1) % beatsPerBar_;
                triggerClick(currentBeatInBar_ == 0);
                if (remainingCountInBeats_ > 0) {
                    --remainingCountInBeats_;
                }
            }
        }

        if (clickSamplesRemaining_ > 0) {
            const float progress = 1.0f - static_cast<float>(clickSamplesRemaining_) / static_cast<float>(std::max(1, clickTotalSamples_));
            const float env = std::exp(-progress * 8.0f);
            float sample = 0.0f;

            switch (soundType_) {
                case ClickSoundType::WOODBLOCK: {
                    const float s1 = std::sin(static_cast<float>(clickPhase_));
                    const float s2 = std::sin(static_cast<float>(clickPhase_ * 2.41));
                    sample = (s1 * 0.7f + s2 * 0.3f) * env;
                    break;
                }
                case ClickSoundType::DIGITAL_BEEP:
                    sample = std::sin(static_cast<float>(clickPhase_)) * env;
                    break;
                case ClickSoundType::RIMSHOT: {
                    noiseSeed_ ^= noiseSeed_ << 13;
                    noiseSeed_ ^= noiseSeed_ >> 17;
                    noiseSeed_ ^= noiseSeed_ << 5;
                    const float noise = (static_cast<float>(noiseSeed_ & 0xFFFF) / 32768.0f) - 1.0f;
                    const float body = std::sin(static_cast<float>(clickPhase_));
                    sample = (body * 0.65f + noise * 0.35f) * env;
                    break;
                }
                case ClickSoundType::HIHAT: {
                    noiseSeed_ ^= noiseSeed_ << 13;
                    noiseSeed_ ^= noiseSeed_ >> 17;
                    noiseSeed_ ^= noiseSeed_ << 5;
                    const float noise = (static_cast<float>(noiseSeed_ & 0xFFFF) / 32768.0f) - 1.0f;
                    const float metallic = std::sin(static_cast<float>(clickPhase_)) * 0.3f;
                    sample = (noise * 0.7f + metallic) * env;
                    break;
                }
            }

            const float amp = volume_ * (clickAccented_ ? 0.55f : 0.36f);
            stereoBuffer[i * 2] = clampf(stereoBuffer[i * 2] + sample * amp, -1.0f, 1.0f);
            stereoBuffer[i * 2 + 1] = clampf(stereoBuffer[i * 2 + 1] + sample * amp, -1.0f, 1.0f);

            clickPhase_ += kTwoPi * clickFreq_ / sampleRate_;
            if (clickPhase_ >= kTwoPi) clickPhase_ -= kTwoPi;
            --clickSamplesRemaining_;
        }
    }
}

} // namespace musicspeed
