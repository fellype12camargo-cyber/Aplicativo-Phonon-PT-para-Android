cmake_minimum_required(VERSION 3.22.1)
project(phonon_jni C)

# A libptts_ffi NÃO é ligada aqui: é aberta com dlopen em tempo de execução,
# para escolher a versão certa para a CPU e não fechar o app se ela faltar.
add_library(phonon_jni SHARED phonon_jni.c phonon_dsp.c)
target_compile_options(phonon_jni PRIVATE -O3 -ffast-math -fvisibility=hidden -Wall)
# Páginas de 16 KB (exigência dos Android 15+)
target_link_options(phonon_jni PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(phonon_jni log dl m)
