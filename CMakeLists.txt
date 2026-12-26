cmake_minimum_required(VERSION 3.22)
project(BackgroundJD VERSION 0.2.0 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Nucleo compartilhado (Windows VST3 + Android APK via JUCE nas cascas)
add_library(shine_mp3 STATIC
    core/third_party/shine/bitstream.c core/third_party/shine/huffman.c
    core/third_party/shine/l3bitstream.c core/third_party/shine/l3loop.c
    core/third_party/shine/l3mdct.c core/third_party/shine/l3subband.c
    core/third_party/shine/layer3.c core/third_party/shine/reservoir.c
    core/third_party/shine/tables.c)
target_include_directories(shine_mp3 PUBLIC core/third_party/shine)
add_library(backgroundjd_core core/src/Generator.cpp core/src/Tab.cpp core/src/KeyDetect.cpp)
target_include_directories(backgroundjd_core PUBLIC core/include)

add_executable(backgroundjd_cli tools/main.cpp)
target_link_libraries(backgroundjd_cli PRIVATE backgroundjd_core)

enable_testing()
add_executable(backgroundjd_tests core/tests/test_generator.cpp)
target_link_libraries(backgroundjd_tests PRIVATE backgroundjd_core)
add_test(NAME generator COMMAND backgroundjd_tests)
add_executable(backgroundjd_keydetect_tests core/tests/test_keydetect.cpp)
target_link_libraries(backgroundjd_keydetect_tests PRIVATE backgroundjd_core)
add_test(NAME keydetect COMMAND backgroundjd_keydetect_tests)

# Fase 1: plugin VST3 com JUCE (GPLv3). Desligado por padrao para o CI
# do nucleo ser rapido; o job de release liga com -DBJD_BUILD_PLUGIN=ON.
option(BJD_BUILD_PLUGIN "Compilar o plugin VST3 (JUCE)" OFF)
if(BJD_BUILD_PLUGIN)
    include(FetchContent)
    FetchContent_Declare(JUCE
        GIT_REPOSITORY https://github.com/juce-framework/JUCE.git
        GIT_TAG 8.0.4
        GIT_SHALLOW TRUE)
    FetchContent_MakeAvailable(JUCE)

    juce_add_plugin(BackgroundJDPlugin
        COMPANY_NAME "JD Backing"
        PLUGIN_MANUFACTURER_CODE Bgjd
        PLUGIN_CODE Bjd1
        FORMATS VST3 Standalone
        PRODUCT_NAME "JD Backing"
        IS_SYNTH TRUE
        NEEDS_MIDI_INPUT TRUE
        NEEDS_MIDI_OUTPUT TRUE
        COPY_PLUGIN_AFTER_BUILD FALSE)

    target_sources(BackgroundJDPlugin PRIVATE
        plugin/PluginProcessor.cpp
        plugin/PluginEditor.cpp
        plugin/MidiEditor.cpp)
    target_compile_definitions(BackgroundJDPlugin PUBLIC
        JUCE_WEB_BROWSER=0
        JUCE_USE_CURL=0
        JUCE_VST3_CAN_REPLACE_VST2=0)
    target_link_libraries(BackgroundJDPlugin PRIVATE
        backgroundjd_core
        shine_mp3
        juce::juce_audio_utils
        juce::juce_recommended_config_flags
        juce::juce_recommended_lto_flags
        juce::juce_recommended_warning_flags)
endif()

# TODO Fase 3: app Android standalone com JUCE - APK (mesmo nucleo)
