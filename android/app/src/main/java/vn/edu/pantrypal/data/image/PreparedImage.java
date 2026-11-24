package vn.edu.pantrypal.data.image;

import java.io.File;

public record PreparedImage(File file, String mimeType, int width, int height) {}
