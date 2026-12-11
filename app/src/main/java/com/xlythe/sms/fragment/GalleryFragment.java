package com.xlythe.sms.fragment;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import com.xlythe.sms.R;
import com.xlythe.sms.adapter.AttachmentAdapter;
import com.xlythe.sms.decoration.GalleryItemDecoration;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import static com.xlythe.sms.util.PermissionUtils.hasPermissions;

/**
 * The composer's gallery panel: the phone's photos and videos, newest first. Tapping one picks it
 * for the next message, where it waits in the composer with anything else picked or pasted, and
 * tapping it again takes it back out. The composer's screen holds the picks.
 */
public class GalleryFragment extends Fragment implements AttachmentAdapter.OnItemClickListener, LoaderManager.LoaderCallbacks<Cursor> {
    /** The screen that holds the picks: the conversation, whose composer shows them. */
    public interface Host {
        /** The item's place among the picks, from 1, or 0 if it isn't picked. */
        int pickOrder(@NonNull Uri uri);

        /** Picks the item for the next message, or takes it back out if it's picked. */
        void togglePick(@NonNull Uri uri);

        /** Whether the composer is still copying a selection. */
        boolean isImportingFiles();

        /** Copies the files into the draft while the picker grants access to them. */
        void importFiles(@NonNull List<Uri> media);

        /** How many picks a send would send now: 0 while nothing can be sent. */
        int sendablePicks();

        /** Sends the picks with anything typed, then closes the panel. */
        void sendPicks();

        /** The conversation's colour. */
        @ColorInt
        int conversationColor();
    }


    static String[] mediaPermissions() {
        if (Build.VERSION.SDK_INT >= 34) {
            return new String[] {
                    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
            };
        } else if (Build.VERSION.SDK_INT >= 33) {
            return new String[] {
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
            };
        } else if (Build.VERSION.SDK_INT >= 29) {
            return new String[] {
                    Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION,
            };
        } else {
            return new String[] {
                    Manifest.permission.READ_EXTERNAL_STORAGE,
            };
        }
    }

    private static final int REQUEST_MEDIA = 2;

    public static GalleryFragment newInstance() {
        return new GalleryFragment();
    }

    private Cursor mCursor;
    private AttachmentAdapter mAdapter;
    private RecyclerView mAttachments;
    private View mPermissionPrompt;
    private View mManageSelection;
    private View mBrowseFiles;
    private View mImportProgress;
    private final ActivityResultLauncher<String[]> mOpenFiles = registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(), media -> {
                Host host = host();
                if (host != null && !media.isEmpty()) host.importFiles(media);
            });
    /** Sends the picks from the panel, shown while there are any. */
    private ExtendedFloatingActionButton mSendPicks;
    /** Whether this screen has asked for where photos were taken, so a refusal isn't asked again in a loop. */
    private boolean mAskedForLocation;

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (requestCode == REQUEST_MEDIA) {
            if (getView() != null) {
                refreshGallery();
            }
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        final ViewGroup rootView = (ViewGroup) inflater.inflate(R.layout.fragment_gallery, container, false);

        mAttachments = (RecyclerView) rootView.findViewById(R.id.attachments);
        mAttachments.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        mAttachments.addItemDecoration(new GalleryItemDecoration(getResources().getDrawable(R.drawable.divider_attach)));

        mPermissionPrompt = rootView.findViewById(R.id.layout_permissions);
        mPermissionPrompt.findViewById(R.id.request_permissions).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestMedia();
            }
        });

        mManageSelection = rootView.findViewById(R.id.manage_selection);
        mManageSelection.setOnClickListener(v -> requestMedia());

        mBrowseFiles = rootView.findViewById(R.id.browse_files);
        mImportProgress = rootView.findViewById(R.id.gallery_import_progress);
        mBrowseFiles.setOnClickListener(v -> {
            try {
                mOpenFiles.launch(new String[] {"image/*", "video/*"});
            } catch (ActivityNotFoundException noFilesApp) {
                Toast.makeText(requireContext(), R.string.gallery_files_unavailable, Toast.LENGTH_SHORT).show();
            }
        });

        mSendPicks = rootView.findViewById(R.id.send_picks);
        Host host = host();
        if (host != null) {
            mSendPicks.setBackgroundTintList(ColorStateList.valueOf(host.conversationColor()));
            mSendPicks.setOnClickListener(v -> host.sendPicks());
        }
        showSendPicks(/* animate= */ false);
        return rootView;
    }

    private void requestMedia() {
        // The media request includes the location, so a refusal there counts as asking for it.
        mAskedForLocation = true;
        requestPermissions(mediaPermissions(), REQUEST_MEDIA);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshGallery();
    }

    static boolean hasGalleryAccess(Context context) {
        if (Build.VERSION.SDK_INT < 33) {
            return hasPermissions(context, Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        return hasPermissions(context, Manifest.permission.READ_MEDIA_IMAGES)
                || hasPermissions(context, Manifest.permission.READ_MEDIA_VIDEO)
                || (Build.VERSION.SDK_INT >= 34
                    && hasPermissions(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
    }

    private void refreshGallery() {
        boolean granted = hasGalleryAccess(requireContext());
        boolean canReselect = Build.VERSION.SDK_INT >= 34 && granted && !hasPermissions(requireContext(),
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO);
        mManageSelection.setVisibility(canReselect ? View.VISIBLE : View.GONE);
        mAttachments.setVisibility(granted ? View.VISIBLE : View.GONE);
        mPermissionPrompt.setVisibility(granted ? View.GONE : View.VISIBLE);
        LoaderManager loaders = LoaderManager.getInstance(this);
        // Drop rows from the previous grant before querying the current selection.
        loaders.destroyLoader(0);
        if (granted) {
            loaders.initLoader(0, null, this);
            askForLocation();
        }
    }

    /**
     * Asks for where gallery photos were taken. The default SMS role grants the media permissions
     * by itself, so the gallery opens without asking for anything, and without this permission the
     * media provider strips the location from every photo Fetch reads.
     */
    private void askForLocation() {
        if (Build.VERSION.SDK_INT < 29 || mAskedForLocation
                || hasPermissions(requireContext(), Manifest.permission.ACCESS_MEDIA_LOCATION)) {
            return;
        }
        mAskedForLocation = true;
        requestPermissions(new String[] {Manifest.permission.ACCESS_MEDIA_LOCATION}, REQUEST_MEDIA);
    }

    @NonNull
    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        String[] projection = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
        };

        // Return only video and image metadata.
        String selection = MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                + " OR "
                + MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;

        Uri queryUri = MediaStore.Files.getContentUri("external");

        return new CursorLoader(
                getContext(),
                queryUri,
                projection,
                selection,
                null,
                MediaStore.Files.FileColumns.DATE_ADDED + " DESC"
        );
    }

    @Override
    public void onLoadFinished(@NonNull Loader<Cursor> loader, Cursor cursor) {
        mCursor = cursor;
        mAdapter = cursor == null ? null : new AttachmentAdapter(requireContext(), cursor, this);
        mAttachments.setAdapter(mAdapter);
    }

    @Override
    public void onLoaderReset(@NonNull Loader<Cursor> loader) {
        mCursor = null;
        mAdapter = null;
        mAttachments.setAdapter(null);
    }

    @Override
    public void onDestroyView() {
        LoaderManager.getInstance(this).destroyLoader(0);
        mBrowseFiles = null;
        mImportProgress = null;
        mSendPicks = null;
        super.onDestroyView();
    }

    @Override
    public void onItemClick(int position) {
        if (mCursor == null || !mCursor.moveToPosition(position)) {
            return;
        }
        ((Host) requireActivity()).togglePick(AttachmentAdapter.getMediaUri(mCursor));
    }

    @Override
    public int pickOrder(@NonNull Uri uri) {
        return ((Host) requireActivity()).pickOrder(uri);
    }

    /** Shows the picks again after they changed, here or elsewhere, such as a photo taken out of the composer. */
    public void onPicksChanged() {
        if (mAdapter != null) {
            mAdapter.notifyDataSetChanged();
        }
        if (mSendPicks != null) {
            showSendPicks(/* animate= */ true);
        }
    }

    /** The screen that holds the picks, or null under a screen that can't send them. */
    @Nullable
    private Host host() {
        return getActivity() instanceof Host ? (Host) getActivity() : null;
    }

    /** Shows the send button with the number of picks while there are any, and hides it when there are none. */
    private void showSendPicks(boolean animate) {
        Host host = host();
        boolean importing = host != null && host.isImportingFiles();
        mBrowseFiles.setEnabled(host != null && !importing);
        mImportProgress.setVisibility(importing ? View.VISIBLE : View.GONE);
        int picks = host != null ? host.sendablePicks() : 0;
        if (picks > 0) {
            mSendPicks.setText(String.valueOf(picks));
            // It shrinks to its icon when it's attached with no text, and stays shrunk once it has some.
            mSendPicks.setExtended(true);
            mSendPicks.setContentDescription(
                    getResources().getQuantityString(R.plurals.gallery_send_picks, picks, picks));
            if (animate) {
                mSendPicks.show();
            } else {
                mSendPicks.setVisibility(View.VISIBLE);
            }
        } else if (!animate) {
            mSendPicks.setVisibility(View.GONE);
        } else {
            mSendPicks.hide();
        }
    }
}
