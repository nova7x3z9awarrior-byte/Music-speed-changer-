#include "OboeAudioEngine.h"
#include "../dsp/FftUtils.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace musicspeed {

OboeAudioEngine::OboeAudioEngine() {
    rawReadBuf_.assign(kMaxStagingFrames * 2, 0.0f);
    processedBuf_.assign(kMaxStagingFrames * 2, 0.0f);
    timePitch_.prepare(44100.0, kMaxStagingFrames);
    eq_.prepare(44100.0);
    effects_.prepare(44100.0);
    metronome_.prepare(44100.0);
}

OboeAudioEngine::~OboeAudioEngine() {
    closeStream();
}

bool OboeAudioEngine::initStream(int preferredSampleRate, int framesPerBurst) {
    closeStream();

    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
           ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
           ->setSharingMode(oboe::SharingMode::Shared)
           ->setFormat(oboe::AudioFormat::Float)
           ->setChannelCount(oboe::ChannelCount::Stereo)
           ->setUsage(oboe::Usage::Media)
           ->setContentType(oboe::ContentType::Music)
           ->setDataCallback(this)
           ->setErrorCallback(this);

    if (preferredSampleRate > 0) {
        builder.setSampleRate(preferredSampleRate);
    }
    if (framesPerBurst > 0) {
        builder.setFramesPerDataCallback(framesPerBurst);
    }

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK || !stream_) {
        // Fallback without LowLatency if device rejects low-latency profile
        builder.setPerformanceMode(oboe::PerformanceMode::None);
        result = builder.openStream(stream_);
        if (result != oboe::Result::OK || !stream_) {
            return false;
        }
    }

    streamSampleRate_ = stream_->getSampleRate();
    timePitch_.prepare(streamSampleRate_, kMaxStagingFrames);
    eq_.prepare(streamSampleRate_);
    effects_.prepare(streamSampleRate_);
    metronome_.prepare(streamSampleRate_);
    paramsDirty_.store(true);

    result = stream_->requestStart();
    return result == oboe::Result::OK;
}

void OboeAudioEngine::closeStream() {
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

void OboeAudioEngine::loadTrackPcm(const float* stereoPcm, int numFrames, int sampleRate) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    sourceSampleRate_ = std::max(8000, sampleRate);
    if (stereoPcm && numFrames > 0) {
        trackBuffer_.assign(stereoPcm, stereoPcm + static_cast<size_t>(numFrames) * 2);
        totalFrames_ = numFrames;
    } else {
        trackBuffer_.clear();
        totalFrames_ = 0;
    }
    currentFrame_.store(0);
    trackFinished_.store(false);
    loopStartFrame_.store(0);
    loopEndFrame_.store(totalFrames_);
    timePitch_.reset();
    eq_.reset();
    effects_.reset();

    if (streamSampleRate_ != sourceSampleRate_ || !stream_) {
        initStream(sourceSampleRate_, 0);
    }
}

void OboeAudioEngine::clearTrack() {
    isPlaying_.store(false);
    std::lock_guard<std::mutex> lock(dataMutex_);
    trackBuffer_.clear();
    totalFrames_ = 0;
    currentFrame_.store(0);
}

void OboeAudioEngine::setStemModeEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    stemModeEnabled_ = enabled;
}

void OboeAudioEngine::loadStemPcm(int stemIndex, const float* stereoPcm, int numFrames) {
    if (stemIndex < 0 || stemIndex >= kMaxStems) return;
    std::lock_guard<std::mutex> lock(dataMutex_);
    if (stereoPcm && numFrames > 0) {
        stemBuffers_[stemIndex].assign(stereoPcm, stereoPcm + static_cast<size_t>(numFrames) * 2);
    } else {
        stemBuffers_[stemIndex].clear();
    }
}

void OboeAudioEngine::clearStems() {
    std::lock_guard<std::mutex> lock(dataMutex_);
    stemModeEnabled_ = false;
    for (auto& buf : stemBuffers_) buf.clear();
    for (auto& st : stemStates_) st = StemMixState{};
}

void OboeAudioEngine::setStemState(int stemIndex, bool enabled, bool muted, bool solo, float volume) {
    if (stemIndex < 0 || stemIndex >= kMaxStems) return;
    std::lock_guard<std::mutex> lock(dataMutex_);
    stemStates_[stemIndex].enabled = enabled;
    stemStates_[stemIndex].muted = muted;
    stemStates_[stemIndex].solo = solo;
    stemStates_[stemIndex].volume = clampf(volume, 0.0f, 2.0f);
}

void OboeAudioEngine::play() {
    if (totalFrames_ > 0 && currentFrame_.load() >= totalFrames_) {
        currentFrame_.store(0);
    }
    trackFinished_.store(false);
    if (!stream_) {
        initStream(sourceSampleRate_, 0);
    } else if (stream_->getState() != oboe::StreamState::Started) {
        stream_->requestStart();
    }
    isPlaying_.store(true);
}

void OboeAudioEngine::pause() {
    isPlaying_.store(false);
}

void OboeAudioEngine::stop() {
    isPlaying_.store(false);
    currentFrame_.store(0);
    timePitch_.reset();
    effects_.reset();
}

void OboeAudioEngine::seekToMs(double positionMs) {
    const int64_t target = static_cast<int64_t>((positionMs * 0.001) * sourceSampleRate_);
    const int64_t clamped = std::max<int64_t>(0, std::min(totalFrames_, target));
    currentFrame_.store(clamped);
    trackFinished_.store(false);
}

double OboeAudioEngine::getPositionMs() const {
    if (sourceSampleRate_ <= 0) return 0.0;
    return (static_cast<double>(currentFrame_.load()) / static_cast<double>(sourceSampleRate_)) * 1000.0;
}

double OboeAudioEngine::getDurationMs() const {
    if (sourceSampleRate_ <= 0) return 0.0;
    return (static_cast<double>(totalFrames_) / static_cast<double>(sourceSampleRate_)) * 1000.0;
}

bool OboeAudioEngine::consumeTrackFinished() {
    return trackFinished_.exchange(false);
}

void OboeAudioEngine::setTimePitchParams(
    float tempoPercent,
    float pitchSemitones,
    bool linkTempoPitch,
    bool formantEnabled,
    bool formantAuto,
    float manualFormantSemitones
) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    tempoRatio_ = clampf(tempoPercent / 100.0f, 0.15f, 5.0f);
    pitchSemitones_ = clampf(pitchSemitones, -24.0f, 24.0f);
    linkTempoPitch_ = linkTempoPitch;
    formantEnabled_ = formantEnabled;
    formantAuto_ = formantAuto;
    manualFormantSemitones_ = clampf(manualFormantSemitones, -12.0f, 12.0f);
    paramsDirty_.store(true);
}

void OboeAudioEngine::setReverse(bool reverse) {
    reverse_.store(reverse);
}

void OboeAudioEngine::setLoopParams(bool enabled, double startMs, double endMs) {
    const int64_t startF = std::max<int64_t>(0, static_cast<int64_t>((startMs * 0.001) * sourceSampleRate_));
    const int64_t endF = std::min(totalFrames_, std::max(startF + 1024, static_cast<int64_t>((endMs * 0.001) * sourceSampleRate_)));
    loopStartFrame_.store(startF);
    loopEndFrame_.store(endF);
    loopEnabled_.store(enabled);
}

void OboeAudioEngine::setEqEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    eqEnabled_ = enabled;
    paramsDirty_.store(true);
}

void OboeAudioEngine::setEqPreampDb(float preampDb) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    eqPreampDb_ = preampDb;
    paramsDirty_.store(true);
}

void OboeAudioEngine::setEqBandGainDb(int band, float gainDb) {
    if (band < 0 || band >= BiquadEQ::kNumBands) return;
    std::lock_guard<std::mutex> lock(paramMutex_);
    eqBands_[band] = gainDb;
    paramsDirty_.store(true);
}

void OboeAudioEngine::setEqAllBandsDb(const float* gainsDb, int count) {
    if (!gainsDb) return;
    std::lock_guard<std::mutex> lock(paramMutex_);
    const int n = std::min(count, BiquadEQ::kNumBands);
    for (int i = 0; i < n; ++i) eqBands_[i] = gainsDb[i];
    paramsDirty_.store(true);
}

void OboeAudioEngine::setEffectsParams(const EffectsParams& params) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    effectsParams_ = params;
    paramsDirty_.store(true);
}

void OboeAudioEngine::setMetronomeParams(bool enabled, float bpm, float volume, int beatsPerBar, int soundType, int countInBars) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    metroEnabled_ = enabled;
    metroBpm_ = bpm;
    metroVolume_ = volume;
    metroBeatsPerBar_ = beatsPerBar;
    metroSoundType_ = soundType;
    metroCountInBars_ = countInBars;
    paramsDirty_.store(true);
}

void OboeAudioEngine::triggerMetronomeCountIn() {
    metronome_.triggerCountIn();
}

int OboeAudioEngine::getMetronomeBeatIndex() const {
    return metronome_.getCurrentBeatIndex();
}

void OboeAudioEngine::applyPendingParams() {
    if (!paramsDirty_.load()) return;
    std::unique_lock<std::mutex> lock(paramMutex_, std::try_to_lock);
    if (!lock.owns_lock()) return;

    timePitch_.setParameters(tempoRatio_, pitchSemitones_, linkTempoPitch_, formantEnabled_, formantAuto_, manualFormantSemitones_);
    eq_.setEnabled(eqEnabled_);
    eq_.setPreampDb(eqPreampDb_);
    eq_.setAllBandsDb(eqBands_.data(), BiquadEQ::kNumBands);
    effects_.setParams(effectsParams_);
    metronome_.setEnabled(metroEnabled_);
    metronome_.setBpm(metroBpm_);
    metronome_.setVolume(metroVolume_);
    metronome_.setTimeSignature(metroBeatsPerBar_);
    metronome_.setClickSound(metroSoundType_);
    metronome_.setCountInBars(metroCountInBars_);
    paramsDirty_.store(false);
}

int OboeAudioEngine::readMixFrames(int64_t startFrame, float* dstStereo, int numFrames, bool reverse) {
    if (totalFrames_ <= 0 || numFrames <= 0) return 0;

    bool anyStemReady = false;
    bool anySolo = false;
    if (stemModeEnabled_) {
        for (int s = 0; s < kMaxStems; ++s) {
            if (!stemBuffers_[s].empty()) {
                anyStemReady = true;
                if (stemStates_[s].enabled && stemStates_[s].solo) anySolo = true;
            }
        }
    }

    int readCount = 0;
    for (int i = 0; i < numFrames; ++i) {
        const int64_t idx = reverse ? (startFrame - i) : (startFrame + i);
        if (idx < 0 || idx >= totalFrames_) break;

        if (!anyStemReady) {
            dstStereo[i * 2] = trackBuffer_[idx * 2];
            dstStereo[i * 2 + 1] = trackBuffer_[idx * 2 + 1];
        } else {
            float mixL = 0.0f;
            float mixR = 0.0f;
            for (int s = 0; s < kMaxStems; ++s) {
                const auto& buf = stemBuffers_[s];
                if (buf.empty()) continue;
                const auto& st = stemStates_[s];
                if (!st.enabled || st.muted) continue;
                if (anySolo && !st.solo) continue;
                if (idx * 2 + 1 < static_cast<int64_t>(buf.size())) {
                    mixL += buf[idx * 2] * st.volume;
                    mixR += buf[idx * 2 + 1] * st.volume;
                }
            }
            dstStereo[i * 2] = clampf(mixL, -1.5f, 1.5f);
            dstStereo[i * 2 + 1] = clampf(mixR, -1.5f, 1.5f);
        }
        ++readCount;
    }
    return readCount;
}

oboe::DataCallbackResult OboeAudioEngine::onAudioReady(
    oboe::AudioStream* /*audioStream*/,
    void* audioData,
    int32_t numFrames
) {
    auto* out = static_cast<float*>(audioData);
    std::memset(out, 0, static_cast<size_t>(numFrames) * 2 * sizeof(float));

    applyPendingParams();

    if (!isPlaying_.load()) {
        // Standalone metronome still ticks when enabled even if paused
        metronome_.processAndMix(out, numFrames);
        return oboe::DataCallbackResult::Continue;
    }

    std::unique_lock<std::mutex> lock(dataMutex_, std::try_to_lock);
    if (!lock.owns_lock() || totalFrames_ <= 0) {
        return oboe::DataCallbackResult::Continue;
    }

    const bool rev = reverse_.load();
    const bool looping = loopEnabled_.load();
    const int64_t loopA = loopStartFrame_.load();
    const int64_t loopB = std::min(totalFrames_, std::max(loopA + 256, loopEndFrame_.load()));

    // Determine how many raw source frames to feed based on speed (tempoRatio_)
    const int framesToProcess = std::min(numFrames, kMaxStagingFrames);
    const int rawNeeded = std::min(
        kMaxStagingFrames - 16,
        std::max(128, static_cast<int>(std::ceil(framesToProcess * tempoRatio_)) + 64)
    );

    int64_t pos = currentFrame_.load();
    int filledRaw = 0;

    while (filledRaw < rawNeeded) {
        if (looping) {
            if (!rev && pos >= loopB) pos = loopA;
            if (rev && pos <= loopA) pos = loopB - 1;
        } else {
            if ((!rev && pos >= totalFrames_) || (rev && pos < 0)) {
                break;
            }
        }

        int chunk = rawNeeded - filledRaw;
        if (looping) {
            if (!rev) chunk = static_cast<int>(std::min<int64_t>(chunk, loopB - pos));
            else chunk = static_cast<int>(std::min<int64_t>(chunk, pos - loopA + 1));
        }
        chunk = std::max(0, chunk);
        if (chunk == 0) break;

        const int got = readMixFrames(pos, rawReadBuf_.data() + filledRaw * 2, chunk, rev);
        if (got <= 0) break;

        filledRaw += got;
        pos = rev ? (pos - got) : (pos + got);
    }

    if (filledRaw == 0) {
        isPlaying_.store(false);
        trackFinished_.store(true);
        metronome_.processAndMix(out, numFrames);
        return oboe::DataCallbackResult::Continue;
    }

    int consumed = 0;
    const int produced = timePitch_.processChunk(
        rawReadBuf_.data(),
        filledRaw,
        processedBuf_.data(),
        framesToProcess,
        &consumed
    );

    // Advance currentFrame_ accurately by consumed source frames
    int64_t startPos = currentFrame_.load();
    int64_t nextPos = rev ? (startPos - consumed) : (startPos + consumed);
    if (looping) {
        const int64_t span = std::max<int64_t>(1, loopB - loopA);
        if (!rev && nextPos >= loopB) {
            nextPos = loopA + ((nextPos - loopA) % span);
        } else if (rev && nextPos < loopA) {
            nextPos = loopB - 1 - ((loopA - 1 - nextPos) % span);
        }
    } else {
        if (!rev && nextPos >= totalFrames_) {
            nextPos = totalFrames_;
            isPlaying_.store(false);
            trackFinished_.store(true);
        } else if (rev && nextPos < 0) {
            nextPos = 0;
            isPlaying_.store(false);
            trackFinished_.store(true);
        }
    }
    currentFrame_.store(nextPos);

    if (produced > 0) {
        eq_.processStereoInterleaved(processedBuf_.data(), produced);
        effects_.processStereoInterleaved(processedBuf_.data(), produced);
        std::memcpy(out, processedBuf_.data(), static_cast<size_t>(produced) * 2 * sizeof(float));
    }

    metronome_.processAndMix(out, numFrames);
    return oboe::DataCallbackResult::Continue;
}

void OboeAudioEngine::onErrorAfterClose(oboe::AudioStream* /*audioStream*/, oboe::Result /*error*/) {
    if (isPlaying_.load()) {
        initStream(sourceSampleRate_, 0);
    }
}

AnalysisResult OboeAudioEngine::analyzeLoadedTrack() {
    std::lock_guard<std::mutex> lock(dataMutex_);
    if (trackBuffer_.empty() || totalFrames_ <= 0) {
        return AnalysisResult{};
    }
    return AudioAnalyzer::analyze(trackBuffer_.data(), static_cast<int>(totalFrames_), sourceSampleRate_);
}

std::vector<float> OboeAudioEngine::renderOffline(double startMs, double endMs, int* outSampleRate) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    if (outSampleRate) *outSampleRate = sourceSampleRate_;
    if (totalFrames_ <= 0) return {};

    int64_t startF = std::max<int64_t>(0, static_cast<int64_t>((startMs * 0.001) * sourceSampleRate_));
    int64_t endF = (endMs > startMs)
        ? std::min(totalFrames_, static_cast<int64_t>((endMs * 0.001) * sourceSampleRate_))
        : totalFrames_;
    if (endF <= startF) return {};

    // Snapshot params
    float tempoR, pitchS, manFormant, eqPreamp;
    bool linkTP, fmtEn, fmtAuto, eqEn, rev;
    std::array<float, BiquadEQ::kNumBands> eqB;
    EffectsParams fxP;
    {
        std::lock_guard<std::mutex> plock(paramMutex_);
        tempoR = tempoRatio_;
        pitchS = pitchSemitones_;
        linkTP = linkTempoPitch_;
        fmtEn = formantEnabled_;
        fmtAuto = formantAuto_;
        manFormant = manualFormantSemitones_;
        eqEn = eqEnabled_;
        eqPreamp = eqPreampDb_;
        eqB = eqBands_;
        fxP = effectsParams_;
        rev = reverse_.load();
    }

    constexpr int kChunkOut = 2048;
    TimePitchProcessor offTimePitch;
    offTimePitch.prepare(sourceSampleRate_, kChunkOut);
    offTimePitch.setParameters(tempoR, pitchS, linkTP, fmtEn, fmtAuto, manFormant);

    BiquadEQ offEq;
    offEq.prepare(sourceSampleRate_);
    offEq.setEnabled(eqEn);
    offEq.setPreampDb(eqPreamp);
    offEq.setAllBandsDb(eqB.data(), BiquadEQ::kNumBands);

    EffectsChain offFx;
    offFx.prepare(sourceSampleRate_);
    offFx.setParams(fxP);

    const int64_t srcSpan = endF - startF;
    const int64_t estOutFrames = static_cast<int64_t>(std::ceil(static_cast<double>(srcSpan) / std::max(0.15f, tempoR))) + 4096;
    std::vector<float> output;
    output.reserve(static_cast<size_t>(estOutFrames) * 2);

    std::vector<float> rawChunk(8192 * 2);
    std::vector<float> outChunk(kChunkOut * 2);

    int64_t cursor = rev ? (endF - 1) : startF;
    int64_t remaining = srcSpan;

    while (remaining > 0) {
        const int toRead = static_cast<int>(std::min<int64_t>(4096, remaining));
        const int got = readMixFrames(cursor, rawChunk.data(), toRead, rev);
        if (got <= 0) break;

        int consumed = 0;
        const int produced = offTimePitch.processChunk(rawChunk.data(), got, outChunk.data(), kChunkOut, &consumed);
        if (produced > 0) {
            offEq.processStereoInterleaved(outChunk.data(), produced);
            offFx.processStereoInterleaved(outChunk.data(), produced);
            output.insert(output.end(), outChunk.data(), outChunk.data() + produced * 2);
        }

        const int step = std::max(1, consumed);
        cursor = rev ? (cursor - step) : (cursor + step);
        remaining -= step;
    }

    return output;
}

} // namespace musicspeed
