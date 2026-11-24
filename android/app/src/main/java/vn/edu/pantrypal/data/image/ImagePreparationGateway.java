package vn.edu.pantrypal.data.image;

import android.net.Uri;

import java.io.IOException;

public interface ImagePreparationGateway {
    PreparedImage prepare(Uri source) throws IOException;
    void delete(PreparedImage image);
}
