# For more information about using CMake with Android Studio, read the
# documentation: https://d.android.com/studio/projects/add-native-code.html

# Sets the minimum version of CMake required to build the native library.

# 说明：本文件当前【未参与构建】。
# build.gradle 的 externalNativeBuild.cmake.path 指向 KataGo 的 cpp/CMakeLists.txt，
# 因此这里的 sgf_parser.c / sgf_converter.c / native_interface.c 不会被编译，libgosgf 不会产出
#（Java 侧的 loadLibrary 与 native 声明已移除，SGF 解析走纯 Java 实现）。
# 如需启用原生 SGF 解析：把 build.gradle 的 cmake path 指向本文件，并恢复 SGFConverter 的 native 声明。
cmake_minimum_required(VERSION 3.18.1)

# Declares and names the project.

project("gosgf")

# Creates and names a library, sets it as either STATIC
# or SHARED, and provides the relative paths to its source code.
# You can define multiple libraries, and CMake builds them for you.
# Gradle automatically packages shared libraries with your APK.

add_library( # Sets the name of the library.
             gosgf

             # Sets the library as a shared library.
             SHARED

             # Provides a relative path to your source file(s).
             sgf_parser.c
             sgf_converter.c
             native_interface.c)

# Searches for a specified prebuilt library and stores the path as a
# variable. Because CMake includes system libraries in the search path by
# default, you only need to specify the name of the public NDK library
# you want to add. CMake verifies that the library exists before
# completing its build.

find_library( # Sets the name of the path variable.
              log-lib

              # Specifies the name of the NDK library that
              # you want CMake to locate.
              log )

# Specifies libraries CMake should link to your target library. You
# can link multiple libraries, such as libraries you define in this
# build script, prebuilt third-party libraries, or system libraries.

 target_link_libraries( # Specifies the target library.
                       gosgf

                       # Links the target library to the log library
                       # included in the NDK.
                       ${log-lib} )