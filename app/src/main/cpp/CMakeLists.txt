cmake_minimum_required(VERSION 3.22.1)
project("nghiastudio_dsp")

add_library(
    nghiastudio_dsp
    SHARED
    audio/wav_writer.cpp
    ai/ai_denoiser.cpp
    dsp/track_mixer.cpp
    dsp/effects_chain.cpp
    jni_bridge.cpp
)

find_library(log-lib log)

target_include_directories(
    nghiastudio_dsp
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/audio
    ${CMAKE_CURRENT_SOURCE_DIR}/ai
    ${CMAKE_CURRENT_SOURCE_DIR}/dsp
)

target_link_libraries(
    nghiastudio_dsp
    ${log-lib}
)
