cmake_minimum_required(VERSION 3.22.1)
project(noskel C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# One CPU library per ARM generation; the best one for the phone is loaded at run time.
set(BUILD_SHARED_LIBS ON)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
foreach(off GGML_NATIVE GGML_OPENMP GGML_LLAMAFILE LLAMA_OPENSSL LLAMA_SUBPROCESS LLAMA_BUILD_TOOLS LLAMA_BUILD_TESTS
            LLAMA_BUILD_EXAMPLES LLAMA_BUILD_SERVER LLAMA_BUILD_APP LLAMA_ALL_WARNINGS)
  set(${off} OFF CACHE BOOL "" FORCE)
endforeach()
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)

set(LLAMA ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp)
add_subdirectory(${LLAMA} llama EXCLUDE_FROM_ALL)

add_library(noskel SHARED noskel.cpp)
target_include_directories(noskel PRIVATE ${LLAMA}/common ${LLAMA}/tools/mtmd)
target_link_libraries(noskel PRIVATE llama-common mtmd llama ggml android log)
target_link_options(noskel PRIVATE -Wl,-z,max-page-size=16384)
