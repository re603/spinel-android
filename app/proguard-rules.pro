# The download tools are unpacked with commons-compress, which creates its
# handlers for zip extra fields by reflection.
-keep class org.apache.commons.compress.archivers.zip.** { *; }
