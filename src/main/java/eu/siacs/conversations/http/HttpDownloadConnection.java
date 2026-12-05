package eu.siacs.conversations.http;

import static eu.siacs.conversations.http.HttpConnectionManager.FileTransferExecutor;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.common.base.Strings;
import com.google.common.io.ByteStreams;
import com.google.common.primitives.Longs;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.SSLHandshakeException;

import eu.siacs.conversations.utils.Consumer;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.DownloadableFile;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.Transferable;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.services.AbstractConnectionManager;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.utils.FileWriterException;
import eu.siacs.conversations.utils.MimeUtils;
import io.ipfs.cid.Cid;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class HttpDownloadConnection implements Transferable {

    private final Message message;
    private final HttpConnectionManager mHttpConnectionManager;
    private final XmppConnectionService mXmppConnectionService;
    private HttpUrl mUrl;
    private DownloadableFile file;
    private int mStatus = Transferable.STATUS_UNKNOWN;
    private boolean acceptedAutomatically = false;
    private boolean downloadToDownloads = false;
    private int mProgress = 0;
    private Call mostRecentCall;
    final private Consumer<DownloadableFile> cb;
    private final SimpleDateFormat fileDateFormat = new SimpleDateFormat("yyyyMMdd_HHmmssSSS", Locale.US);

    HttpDownloadConnection(Message message, HttpConnectionManager manager, Consumer<DownloadableFile> cb) {
        this.message = message;
        this.mHttpConnectionManager = manager;
        this.mXmppConnectionService = manager.getXmppConnectionService();
        this.cb = cb;
    }

    @Override
    public boolean start() {
        if (mXmppConnectionService.hasInternetConnection()) {
            if (this.mStatus == STATUS_OFFER_CHECK_FILESIZE) {
                checkFileSize(true);
            } else {
                download(true);
            }
            return true;
        } else {
            return false;
        }
    }

    public void init(boolean interactive) {
        final Message.FileParams fileParams = message.getFileParams();
        if (message.isFileDeleted()) {
            // The file is gone from local storage, but the message itself is still an attachment:
            // keep TYPE_IMAGE / TYPE_FILE so the chat keeps its preview/download affordances.
            // Downgrading to TYPE_TEXT used to lose the remote URL and made a re-download
            // impossible after the local copy disappeared.
            message.setFileDeleted(false);
            mXmppConnectionService.updateMessage(message);
        }
        this.message.setTransferable(this);
        try {
            if (message.hasFileOnRemoteHost()) {
                mUrl = AesGcmURL.of(fileParams.url);
            } else if (message.isOOb() && fileParams.url != null) {
                mUrl = AesGcmURL.of(fileParams.url);
            } else {
                mUrl = AesGcmURL.of(message.getRawBody().split("\n")[0]);
            }
            final AbstractConnectionManager.Extension extension = AbstractConnectionManager.Extension.of(mUrl.encodedPath());
            if (VALID_CRYPTO_EXTENSIONS.contains(extension.main)) {
                this.message.setEncryption(Message.ENCRYPTION_PGP);
            } else if (message.getEncryption() != Message.ENCRYPTION_OTR
                    && message.getEncryption() != Message.ENCRYPTION_AXOLOTL) {
                this.message.setEncryption(Message.ENCRYPTION_NONE);
            }
            String ext = extension.getExtension();
            if (ext == null && fileParams.getMediaType() != null) {
                ext = MimeUtils.guessExtensionFromMimeType(fileParams.getMediaType());
            }
            final String originalName = fileParams.getName();
            if (originalName != null && !originalName.isEmpty()) {
                if (message.getStatus() == Message.STATUS_RECEIVED) {
                    message.setRelativeFilePath(originalName);
                } else {
                    message.setRelativeFilePath("Sent/" + originalName);
                }
            } else if (ext != null) {
                if (message.getStatus() == Message.STATUS_RECEIVED) {
                    message.setRelativeFilePath(String.format("%s.%s", fileDateFormat.format(new Date(message.getTimeSent())) + "_" + message.getUuid().substring(0, 4), ext));
                } else {
                    message.setRelativeFilePath("Sent/" + String.format("%s.%s", fileDateFormat.format(new Date(message.getTimeSent())) + "_" + message.getUuid().substring(0, 4), ext));
                }
            } else if (Strings.isNullOrEmpty(message.getRelativeFilePath())) {
                if (message.getStatus() == Message.STATUS_RECEIVED) {
                    message.setRelativeFilePath(fileDateFormat.format(new Date(message.getTimeSent())) + "_" + message.getUuid().substring(0, 4));
                } else {
                    message.setRelativeFilePath("Sent/" + fileDateFormat.format(new Date(message.getTimeSent())) + "_" + message.getUuid().substring(0, 4));
                }
            }
            setupFile();
            if (this.message.getEncryption() == Message.ENCRYPTION_AXOLOTL && this.file.getKey() == null) {
                this.message.setEncryption(Message.ENCRYPTION_NONE);
            }
            final Long knownFileSize;
            if (message.getEncryption() == Message.ENCRYPTION_PGP || message.getEncryption() == Message.ENCRYPTION_DECRYPTED) {
                knownFileSize = null;
            } else {
                knownFileSize = message.getFileParams().size;
            }
            Log.d(Config.LOGTAG, "knownFileSize: " + knownFileSize + ", body=" + message.getBody());
            if (knownFileSize != null && interactive) {
                if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL
                        && this.file.getKey() != null) {
                    this.file.setExpectedSize(knownFileSize + 16);
                } else {
                    this.file.setExpectedSize(knownFileSize);
                }
                download(true);
            } else {
                checkFileSize(interactive);
            }
        } catch (final IllegalArgumentException e) {
            this.cancel();
        }
    }

    private void setupFile() {
        final String reference = mUrl.fragment();
        if (reference != null && AesGcmURL.IV_KEY.matcher(reference).matches()) {
            this.file = new DownloadableFile(mXmppConnectionService.getCacheDir(), message.getUuid());
            this.file.setKeyAndIv(CryptoHelper.hexToBytes(reference));
            Log.d(Config.LOGTAG, "create temporary OMEMO encrypted file: " + this.file.getAbsolutePath() + "(" + message.getMimeType() + ")");
        } else if (downloadToDownloads) {
            this.file = mXmppConnectionService.getFileBackend().getFileForAutoDownload(message, originalFilenameFromUrl());
            message.setRelativeFilePath(this.file.getAbsolutePath());
        } else {
            this.file = mXmppConnectionService.getFileBackend().getFile(message, false);
        }
    }

    private String originalFilenameFromUrl() {
        final Message.FileParams fileParams = message.getFileParams();
        if (fileParams != null) {
            final String name = fileParams.getName();
            if (name != null && !name.isEmpty()) {
                return name;
            }
        }
        final List<String> pathSegments = mUrl.pathSegments();
        if (pathSegments != null && !pathSegments.isEmpty()) {
            final String name = pathSegments.get(pathSegments.size() - 1);
            if (name != null && !name.isEmpty()) {
                return name;
            }
        }
        return null;
    }

    private void download(final boolean interactive) {
        changeStatus(STATUS_WAITING);
        Log.d(Config.LOGTAG, "download()", new Exception());
        FileTransferExecutor.execute(new FileDownloader(interactive));
    }

    private void checkFileSize(final boolean interactive) {
        changeStatus(STATUS_WAITING);
        FileTransferExecutor.execute(new FileSizeChecker(interactive));
    }

    @Override
    public void cancel() {
        final Call call = this.mostRecentCall;
        if (call != null && !call.isCanceled()) {
            call.cancel();
        }
        mHttpConnectionManager.finishConnection(this);
        message.setTransferable(null);
        if (message.isFileOrImage()) {
            message.setFileDeleted(true);
        }
        mHttpConnectionManager.updateConversationUi(true);
    }

    private void decryptFile() throws IOException {
        final DownloadableFile outputFile = mXmppConnectionService.getFileBackend().getFile(message, true);

        if (outputFile.getParentFile().mkdirs()) {
            Log.d(Config.LOGTAG, "created parent directories for " + outputFile.getAbsolutePath());
        }

        if (!outputFile.createNewFile()) {
            Log.w(Config.LOGTAG, "unable to create output file " + outputFile.getAbsolutePath());
        }

        final InputStream is = new FileInputStream(this.file);

        outputFile.setKey(this.file.getKey());
        outputFile.setIv(this.file.getIv());
        final OutputStream os = AbstractConnectionManager.createOutputStream(outputFile, false, true);

        ByteStreams.copy(is, os);

        FileBackend.close(is);
        FileBackend.close(os);

        if (!file.delete()) {
            Log.w(Config.LOGTAG, "unable to delete temporary OMEMO encrypted file " + file.getAbsolutePath());
        }

        file = outputFile;
    }

    private void finish() {
        boolean notify = acceptedAutomatically && !message.isRead() && cb == null;
        if (message.getEncryption() == Message.ENCRYPTION_PGP) {
            final Account account = message.getConversation().getAccount();
            if (account != null) {
                notify = account.getPgpDecryptionService().decrypt(message, notify);
            }
        }
        DownloadableFile file;
        final DownloadableFile tmp = mXmppConnectionService.getFileBackend().getFile(message);
        if (downloadToDownloads) {
            file = tmp;
        } else {
            final String extension = MimeUtils.extractRelevantExtension(tmp.getName());
            try {
                mXmppConnectionService.getFileBackend().setupRelativeFilePath(message, new FileInputStream(tmp), extension);
                file = mXmppConnectionService.getFileBackend().getFile(message);
                boolean didRename = tmp.renameTo(file);
                if (!didRename) throw new IOException("rename failed");
            } catch (final IOException e) {
                Log.w(Config.LOGTAG, "Failed to rename downloaded file: " + e);
                file = tmp;
                message.setRelativeFilePath(file.getAbsolutePath());
            } catch (final XmppConnectionService.BlockedMediaException e) {
                file = tmp;
                tmp.delete();
                message.setDeleted(true);
            }
        }
        message.setTransferable(null);
        mXmppConnectionService.updateMessage(message);
        mHttpConnectionManager.finishConnection(this);
        final boolean notifyAfterScan = notify;
        mXmppConnectionService.getFileBackend().updateMediaScanner(file, () -> {
            if (notifyAfterScan) {
                mXmppConnectionService.getNotificationService().push(message);
            }
        });
    }

    private void decryptIfNeeded() throws IOException {
        if (file.getKey() != null && file.getIv() != null) {
            decryptFile();
        }
    }

    private void changeStatus(int status) {
        this.mStatus = status;
        mHttpConnectionManager.updateConversationUi(true);
    }

    private void showToastForException(final Exception e) {
        e.printStackTrace();
        final Call call = mostRecentCall;
        final boolean cancelled = call != null && call.isCanceled();
        if (e == null || cancelled) {
            return;
        }
        if (e instanceof java.net.UnknownHostException) {
            mXmppConnectionService.showErrorToastInUi(R.string.download_failed_server_not_found);
        } else if (e instanceof java.net.ConnectException || e instanceof java.net.SocketTimeoutException) {
            mXmppConnectionService.showErrorToastInUi(R.string.download_failed_could_not_connect);
        } else if (e instanceof FileWriterException) {
            mXmppConnectionService.showErrorToastInUi(R.string.download_failed_could_not_write_file);
        } else if (e instanceof InvalidFileException) {
            mXmppConnectionService.showErrorToastInUi(R.string.download_failed_invalid_file);
        } else {
            mXmppConnectionService.showErrorToastInUi(R.string.download_failed_file_not_found);
        }
    }

    private void updateProgress(long i) {
        this.mProgress = (int) i;
        mHttpConnectionManager.updateConversationUi(false);
    }

    @Override
    public int getStatus() {
        return this.mStatus;
    }

    @Override
    public Long getFileSize() {
        if (this.file != null) {
            return this.file.getExpectedSize();
        } else {
            return null;
        }
    }

    @Override
    public int getProgress() {
        return this.mProgress;
    }

    public Message getMessage() {
        return message;
    }

    void setDownloadToDownloads(boolean value) {
        this.downloadToDownloads = value;
    }

    private class FileSizeChecker implements Runnable {

        private final boolean interactive;

        FileSizeChecker(boolean interactive) {
            this.interactive = interactive;
        }


        @Override
        public void run() {
            check();
        }

        private void retrieveFailed(@Nullable final Exception e) {
            changeStatus(STATUS_OFFER_CHECK_FILESIZE);
            if (interactive) {
                showToastForException(e);
            } else {
                HttpDownloadConnection.this.acceptedAutomatically = false;
                HttpDownloadConnection.this.mXmppConnectionService.getNotificationService().push(message);
            }
            cancel();
        }

        private void check() {
            if (message.getConversation().getAccount() == null) {
                // conversation not yet attached to its account (DB restore window);
                // do not run the HTTP size check against a null account
                changeStatus(STATUS_OFFER_CHECK_FILESIZE);
                cancel();
                return;
            }
            long size;
            try {
                size = retrieveFileSize();
            } catch (final Exception e) {
                Log.d(Config.LOGTAG, "io exception in http file size checker: " + e.getMessage());
                // an explicit user download must not depend on the HEAD request
                // succeeding; fall back to a streaming download of unknown size
                if (interactive && mHttpConnectionManager.hasStoragePermission()) {
                    Log.d(Config.LOGTAG, "falling back to download without known file size");
                    file.setExpectedSize(-1);
                    HttpDownloadConnection.this.acceptedAutomatically = false;
                    download(interactive);
                } else {
                    retrieveFailed(e);
                }
                return;
            }
            final Message.FileParams fileParams = message.getFileParams();
            FileBackend.updateFileParams(message, fileParams.url, size);
            mXmppConnectionService.databaseBackend.updateMessage(message, true);
            file.setExpectedSize(size);
            message.setFileParams(null);
            // an explicit user download must not be gated by the auto-accept size limit;
            // the limit only decides automatic downloads
            if (mHttpConnectionManager.hasStoragePermission()
                    && (interactive
                    || (size <= mHttpConnectionManager.getAutoAcceptFileSize()
                    && mXmppConnectionService.isDataSaverDisabled()))) {
                HttpDownloadConnection.this.acceptedAutomatically = !interactive;
                download(interactive);
            } else {
                changeStatus(STATUS_OFFER);
                HttpDownloadConnection.this.acceptedAutomatically = false;
                if (cb == null) {
                    HttpDownloadConnection.this.mXmppConnectionService.getNotificationService().push(message);
                } else {
                    cb.accept(null);
                }
            }
        }

        private long retrieveFileSize() throws IOException {
            Log.d(Config.LOGTAG, "retrieve file size. interactive:" + interactive);
            changeStatus(STATUS_CHECKING);
            final OkHttpClient client = mHttpConnectionManager.buildHttpClient(
                    mUrl,
                    message.getConversation().getAccount(),
                    interactive
            );
            final Request request = new Request.Builder()
                    .url(URL.stripFragment(mUrl))
                    .addHeader("Accept-Encoding", "identity")
                    .head()
                    .build();
            mostRecentCall = client.newCall(request);
            try {
                final Response response = mostRecentCall.execute();
                throwOnInvalidCode(response);
                final String contentLength = response.header("Content-Length");
                final String contentType = response.header("Content-Type");
                final AbstractConnectionManager.Extension extension = AbstractConnectionManager.Extension.of(mUrl.encodedPath());
                final String originalFilename = HttpConnectionManager.extractFilenameFromResponse(response);
                if (originalFilename != null && !originalFilename.isEmpty()) {
                    final String currentName = message.getRelativeFilePath();
                    if (currentName == null || !currentName.endsWith(originalFilename)) {
                        Log.d(Config.LOGTAG, "rewriting filename from Content-Disposition: " + originalFilename);
                        mXmppConnectionService.getFileBackend().setupRelativeFilePath(message, originalFilename);
                        setupFile();
                    }
                } else if (Strings.isNullOrEmpty(extension.getExtension()) && contentType != null) {
                    final String fileExtension = MimeUtils.guessExtensionFromMimeType(contentType);
                    if (fileExtension != null) {
                        mXmppConnectionService.getFileBackend().setupRelativeFilePath(message, String.format("%s.%s", fileDateFormat.format(new Date(message.getTimeSent())) + "_" + message.getUuid().substring(0, 4), fileExtension), contentType);
                        Log.d(Config.LOGTAG, "rewriting name after not finding extension in url but in content type");
                        setupFile();
                    }
                }
                if (Strings.isNullOrEmpty(contentLength)) {
                    throw new IOException("no content-length found in HEAD response");
                }
                final long size = Long.parseLong(contentLength, 10);
                if (size < 0) {
                    throw new IOException("Server reported negative file size");
                }
                return size;
            } catch (final IOException e) {
                Log.d(Config.LOGTAG, "io exception during HEAD " + e.getMessage());
                throw e;
            } catch (final NumberFormatException e) {
                throw new IOException(e);
            }
        }

    }

    private class FileDownloader implements Runnable {

        private final boolean interactive;

        public FileDownloader(boolean interactive) {
            this.interactive = interactive;
        }

        @Override
        public void run() {
            try {
                if (message.getConversation().getAccount() == null) {
                    // conversation not yet attached to its account (DB restore window);
                    // do not download (needs the account for HTTP auth and PGP decrypt)
                    throw new IllegalStateException("conversation not yet attached to its account");
                }
                changeStatus(STATUS_DOWNLOADING);
                download();
                decryptIfNeeded();
                finish();
                updateImageBounds();
                if (cb != null) cb.accept(file);
            } catch (final SSLHandshakeException e) {
                changeStatus(STATUS_OFFER);
            } catch (final Exception e) {
                final Account account = message.getConversation().getAccount();
                Log.d(Config.LOGTAG, (account == null ? "unattached" : account.getJid().asBareJid()) + ": unable to download file", e);
                if (interactive) {
                    showToastForException(e);
                } else {
                    HttpDownloadConnection.this.acceptedAutomatically = false;
                    HttpDownloadConnection.this.mXmppConnectionService.getNotificationService().push(message);
                }
                changeStatus(STATUS_OFFER);
                cancel();
            }
        }

        private void download() throws Exception {
            final OkHttpClient client = mHttpConnectionManager.buildHttpClient(
                    mUrl,
                    message.getConversation().getAccount(),
                    interactive
            );

            final Request.Builder requestBuilder = new Request.Builder().url(URL.stripFragment(mUrl));

            final FileBackend fileBackend = mXmppConnectionService.getFileBackend();
            final boolean scopedPublicDownload = fileBackend.isScopedStoragePublicDownload(file);
            final long expected = file.getExpectedSize();
            final boolean tryResume =
                    !scopedPublicDownload && expected > 0 && file.exists() && file.getSize() > 0 && file.getSize() < expected;
            final long resumeSize;
            if (tryResume) {
                resumeSize = file.getSize();
                Log.d(Config.LOGTAG, "http download trying resume after " + resumeSize + " of " + expected);
                requestBuilder.addHeader("Range", String.format(Locale.ENGLISH, "bytes=%d-", resumeSize));
            } else {
                resumeSize = 0;
            }
            final Request request = requestBuilder.build();
            mostRecentCall = client.newCall(request);
            final Response response = mostRecentCall.execute();
            throwOnInvalidCode(response);
            final String contentRange = response.header("Content-Range");
            final boolean serverResumed = tryResume && contentRange != null && contentRange.startsWith("bytes " + resumeSize + "-");
            final InputStream inputStream = response.body().byteStream();
            final OutputStream outputStream;
            long transmitted = 0;
            if (tryResume && serverResumed) {
                Log.d(Config.LOGTAG, "server resumed");
                transmitted = file.getSize();
                updateProgress(Math.round(((double) transmitted / expected) * 100));
                outputStream = AbstractConnectionManager.createOutputStream(file, true, false);
            } else {
                final String contentLength = response.header("Content-Length");
                final long size = Strings.isNullOrEmpty(contentLength) ? 0 : Longs.tryParse(contentLength);
                if (expected > 0 && expected != size) {
                    Log.d(Config.LOGTAG, "content-length reported on GET (" + size + ") did not match Content-Length reported on HEAD (" + expected + ")");
                }
                if (scopedPublicDownload) {
                    // scoped storage: create the file through the MediaStore instead of raw file access
                    outputStream = fileBackend.createPublicDownloadOutputStream(file);
                } else {
                    file.getParentFile().mkdirs();
                    Log.d(Config.LOGTAG, "creating file: " + file.getAbsolutePath());
                    if (!file.exists() && !file.createNewFile()) {
                        throw new FileWriterException(file);
                    }
                    outputStream = AbstractConnectionManager.createOutputStream(file, false, false);
                }
            }
            int count;
            final byte[] buffer = new byte[4096];
            while ((count = inputStream.read(buffer)) != -1) {
                transmitted += count;
                try {
                    outputStream.write(buffer, 0, count);
                } catch (final IOException e) {
                    throw new FileWriterException(file);
                }
                if (expected >= 0 && transmitted > expected) {
                    throw new InvalidFileException(String.format("File exceeds expected size of %d", expected));
                }
                if (expected > 0) {
                    updateProgress(Math.round(((double) transmitted / expected) * 100));
                }
            }
            outputStream.flush();
            outputStream.close();
            verifyIntegrityIfNeeded(file);
        }

        /**
         * XEP-0385 §4.2: a client that retrieves shared media MUST verify it against one of the
         * hashes in {@code <media-sharing><file>} and discard the content when none matches. This
         * client only enforces it for a plain (not end-to-end encrypted) transfer, since an OMEMO /
         * PGP payload has its own MAC and its on-disk bytes differ from the shared media anyway.
         */
        private void verifyIntegrityIfNeeded(final DownloadableFile file) throws IOException {
            if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL
                    || message.getEncryption() == Message.ENCRYPTION_PGP
                    || message.getEncryption() == Message.ENCRYPTION_DECRYPTED) {
                return;
            }
            final List<Cid> expected = message.getFileParams().getCids();
            if (expected.isEmpty() || !file.canRead()) {
                return;
            }
            final Cid[] actual;
            try {
                actual = mXmppConnectionService.getFileBackend().calculateCids(new FileInputStream(file));
            } catch (final Exception e) {
                Log.w(Config.LOGTAG, "unable to compute CIDs for integrity check", e);
                return;
            }
            for (final Cid cid : actual) {
                if (expected.contains(cid)) {
                    return;
                }
            }
            // No hash matched: the server (or a man in the middle) served different bytes.
            Log.w(Config.LOGTAG, "downloaded file did not match any SIMS hash; discarding");
            file.delete();
            throw new InvalidFileException("Downloaded content did not match the expected hash");
        }

        private void updateImageBounds() {
            final boolean privateMessage = message.isPrivateMessage();
            final String mime = message.getMimeType();
            // Keep an image an image (XEP-0385 media-type), otherwise fall back to a generic file.
            final boolean image = mime != null && mime.startsWith("image/");
            message.setType(privateMessage ? Message.TYPE_PRIVATE_FILE : (image ? Message.TYPE_IMAGE : Message.TYPE_FILE));
            final String url;
            final String ref = mUrl.fragment();
            if (ref != null && AesGcmURL.IV_KEY.matcher(ref).matches()) {
                url = AesGcmURL.toAesGcmUrl(mUrl);
            } else {
                url = mUrl.toString();
            }
            mXmppConnectionService.getFileBackend().updateFileParams(message, url);
            mXmppConnectionService.updateMessage(message);
        }

    }

    private static void throwOnInvalidCode(final Response response) throws IOException {
        final int code = response.code();
        if (code < 200 || code >= 300) {
            throw new IOException(String.format(Locale.ENGLISH, "HTTP Status code was %d", code));
        }
    }

    private static class InvalidFileException extends IOException {

        private InvalidFileException(final String message) {
            super(message);
        }

    }
}