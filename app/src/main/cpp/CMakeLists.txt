cmake_minimum_required(VERSION 3.22.1)
project(nxpty C)

add_library(nxpty SHARED nxpty.c)

# NDK r27 and lower link with 4 KB max-page-size by default. Android 16 KB
# devices require ELF LOAD segments aligned to 2**14 (16384). NDK r28+
# enables this by default; on r27 it must be requested explicitly.
target_link_options(nxpty PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,-z,common-page-size=16384")
