cmake_minimum_required(VERSION 3.22.1)
project("cadflow_native_bridge")

add_library(cadflow_native_bridge SHARED
    cad_native_bridge.cpp
)

# Extension point: Link LibreDWG (libredwg.a) & tinygltf / Assimp here for native C++ binary decoding
# target_link_libraries(cadflow_native_bridge PRIVATE redwg log android)
find_library(log-lib log)
target_link_libraries(cadflow_native_bridge ${log-lib})
