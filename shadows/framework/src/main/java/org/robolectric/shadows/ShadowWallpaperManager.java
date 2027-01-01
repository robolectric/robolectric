package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.TIRAMISU;

import android.Manifest.permission;
import android.annotation.FloatRange;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.app.wallpaper.WallpaperDescription;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.MathUtils;
import android.util.SparseArray;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.Logger;
import org.xmlpull.v1.XmlPullParserException;

@Implements(WallpaperManager.class)
public class ShadowWallpaperManager {
  private static final String TAG = "ShadowWallpaperManager";
  private static Bitmap lockScreenImage = null;
  private static Bitmap homeScreenImage = null;
  private static Rect lockScreenVisibleCropHint = null;
  private static Rect homeScreenVisibleCropHint = null;
  // These are WallpaperDescriptions, which SDKs before 36 don't have.
  private static Object lockScreenDescription = null;
  private static Object homeScreenDescription = null;
  private static boolean lockScreenAllowBackup = false;
  private static boolean homeScreenAllowBackup = false;
  private static boolean isWallpaperAllowed = true;
  private static boolean isWallpaperSupported = true;
  private static WallpaperInfo wallpaperInfo = null;
  private static final List<WallpaperCommandRecord> wallpaperCommandRecords = new ArrayList<>();
  private static final AtomicInteger wallpaperId = new AtomicInteger(0);
  private static int lockScreenId;
  private static int homeScreenId;
  private static int lockScreenResId;
  private static int homeScreenResId;

  private static float wallpaperDimAmount = 0.0f;
  private static final ArrayList<Float> allWallpaperDimAmounts = new ArrayList<>();

  @Implementation
  protected void sendWallpaperCommand(
      IBinder windowToken, String action, int x, int y, int z, Bundle extras) {
    wallpaperCommandRecords.add(new WallpaperCommandRecord(windowToken, action, x, y, z, extras));
  }

  /**
   * Sets a resource id as the current wallpaper.
   *
   * <p>This only caches the resource id in memory. Calling this will override any previously set
   * resource and does not differentiate between users.
   */
  @Implementation
  protected int setResource(int resid, int which) {
    if ((which & (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK)) == 0) {
      return 0;
    }
    if ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM) {
      homeScreenResId = resid;
      homeScreenId = wallpaperId.incrementAndGet();
    }
    if ((which & WallpaperManager.FLAG_LOCK) == WallpaperManager.FLAG_LOCK) {
      lockScreenResId = resid;
      lockScreenId =
          ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM)
              ? -1
              : wallpaperId.incrementAndGet();
    }
    return ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM)
        ? homeScreenId
        : lockScreenId;
  }

  /**
   * Returns whether the current wallpaper has been set through {@code setResource(int)} or {@link
   * #setResource(int, int)} with the same resource id.
   */
  @Implementation
  protected boolean hasResourceWallpaper(int resid) {
    return resid == lockScreenResId || resid == homeScreenResId;
  }

  /**
   * Caches {@code fullImage} and {@code description} in the memory based on {@code which}.
   *
   * <p>After a success call, any previously set live wallpaper is removed,
   *
   * @param fullImage the bitmap image to be cached in the memory
   * @param description the wallpaper description to be cached in the memory
   * @param allowBackup whether the wallpaper is backup eligible
   * @param which flag indicating which wallpaper to configure with the new bitmap, either {@link
   *     WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM} are valid
   * @throws exception if any of the rect in {@code description.getCropHints()} is not valid or
   *     fullImage is null
   * @return 0 if fails to cache. Otherwise, 1.
   */
  @Implementation(minSdk = BAKLAVA)
  protected int setBitmapWithDescription(
      Bitmap fullImage,
      @ClassName("android.app.wallpaper.WallpaperDescription") Object description,
      boolean allowBackup,
      int which)
      throws IOException {
    if (fullImage == null) {
      throw new IllegalArgumentException("Bitmap cannot be null");
    }
    SparseArray<Rect> cropHints = ((WallpaperDescription) description).getCropHints();
    for (int i = 0; i < cropHints.size(); i++) {
      validateRect(cropHints.valueAt(i));
    }
    if ((which & (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK)) == 0) {
      return 0;
    }
    setBitmapInfo(fullImage, allowBackup, which);
    setDescription(description, which);
    return 1;
  }

  /**
   * Caches {@code bitmapData} and {@code description} in the memory based on {@code which}.
   *
   * <p>After a success call, any previously set live wallpaper is removed,
   *
   * @param bitmapData the input stream which contains a bitmap image to be cached in the memory
   * @param description the wallpaper description to be cached in the memory
   * @param allowBackup whether the wallpaper is backup eligible
   * @param which flag indicating which wallpaper to configure with the input stream, either {@link
   *     WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM} are valid
   * @throws exception if any of the rect in {@code description.getCropHints()} is not valid
   * @return 0 if fails to cache. Otherwise, 1.
   */
  @Implementation(minSdk = BAKLAVA)
  protected int setStreamWithDescription(
      InputStream bitmapData,
      @ClassName("android.app.wallpaper.WallpaperDescription") Object description,
      boolean allowBackup,
      int which)
      throws IOException {
    SparseArray<Rect> cropHints = ((WallpaperDescription) description).getCropHints();
    for (int i = 0; i < cropHints.size(); i++) {
      validateRect(cropHints.valueAt(i));
    }
    if ((which & (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK)) == 0) {
      return 0;
    }
    setStreamInfo(bitmapData, allowBackup, which);
    setDescription(description, which);
    return 1;
  }

  private static void setDescription(Object description, int which) {
    if ((which & WallpaperManager.FLAG_LOCK) == WallpaperManager.FLAG_LOCK) {
      lockScreenDescription = description;
    }
    if ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM) {
      homeScreenDescription = description;
    }
  }

  /**
   * Caches {@code fullImage} in the memory based on {@code which}.
   *
   * <p>After a success call, any previously set live wallpaper is removed,
   *
   * @param fullImage the bitmap image to be cached in the memory
   * @param visibleCropHint the visible crop hint to be cached in the memory
   * @param allowBackup whether the wallpaper is backup eligible
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {WallpaperManager#FLAG_SYSTEM}
   * @return 0 if fails to cache. Otherwise, 1.
   */
  @Implementation
  protected int setBitmap(Bitmap fullImage, Rect visibleCropHint, boolean allowBackup, int which) {
    if ((which & (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK)) == 0) {
      return 0;
    }
    setBitmapInfo(fullImage, allowBackup, which);
    setVisibleCropHint(visibleCropHint, which);
    return 1;
  }

  private static void setBitmapInfo(Bitmap fullImage, boolean allowBackup, int which) {
    if ((which & WallpaperManager.FLAG_LOCK) == WallpaperManager.FLAG_LOCK) {
      lockScreenImage = fullImage;
      lockScreenId =
          ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM)
              ? -1
              : wallpaperId.incrementAndGet();
      lockScreenAllowBackup = allowBackup;
      wallpaperInfo = null;
    }

    if ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM) {
      homeScreenImage = fullImage;
      homeScreenId = wallpaperId.incrementAndGet();
      homeScreenAllowBackup = allowBackup;
      wallpaperInfo = null;
    }
  }

  private static void setVisibleCropHint(Rect visibleCropHint, int which) {
    if ((which & WallpaperManager.FLAG_LOCK) == WallpaperManager.FLAG_LOCK) {
      lockScreenVisibleCropHint = visibleCropHint;
    }
    if ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM) {
      homeScreenVisibleCropHint = visibleCropHint;
    }
  }

  /**
   * Returns the memory cached {@link Bitmap} associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM}.
   * @return The memory cached {@link Bitmap} associated with {@code which}. {@code null} if no
   *     bitmap was set.
   */
  @Nullable
  public Bitmap getBitmap(int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenImage;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenImage;
    }
    return null;
  }

  /**
   * Returns the memory cached {@link Rect} associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM}.
   * @return The memory cached {@link Rect} associated with {@code which}. {@code null} if no rect
   *     was set.
   */
  @Nullable
  public Rect getVisibleCropHint(int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenVisibleCropHint;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenVisibleCropHint;
    }
    return null;
  }

  /**
   * Returns the memory cached {@link SparseArray<Rect>} associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {WallpaperManager#FLAG_SYSTEM}.
   * @return The memory cached {@link SparseArray<Rect>} associated with {@code which}. {@code null}
   *     if no sparse array was set.
   */
  @Nullable
  public SparseArray<Rect> getCropHints(int which) {
    if (which == WallpaperManager.FLAG_LOCK && lockScreenDescription != null) {
      return ((WallpaperDescription) lockScreenDescription).getCropHints();
    } else if (which == WallpaperManager.FLAG_SYSTEM && homeScreenDescription != null) {
      return ((WallpaperDescription) homeScreenDescription).getCropHints();
    }
    return null;
  }

  /**
   * Returns the memory cached {@link WallpaperDescription} associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM}.
   * @return The memory cached {@link WallpaperDescription} associated with {@code which}. {@code
   *     null} if no wallpaper description was set.
   */
  @Nullable
  public @ClassName("android.app.wallpaper.WallpaperDescription") Object getDescription(int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenDescription;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenDescription;
    }
    return null;
  }

  /**
   * Returns the memory cached {@link WallpaperDescription} associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {@link WallpaperManager#FLAG_SYSTEM}.
   * @return The memory cached {@link WallpaperDescription} associated with {@code which}. {@code
   *     null} if no wallpaper description was set.
   */
  @Nullable
  public @ClassName("android.app.wallpaper.WallpaperDescription") Object getWallpaperDescription(
      int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenDescription;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenDescription;
    }
    return null;
  }

  /**
   * Gets a wallpaper file associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {WallpaperManager#FLAG_SYSTEM}
   * @return An open, readable file descriptor to the requested wallpaper image file; {@code null}
   *     if no such wallpaper is configured.
   */
  @Implementation
  @Nullable
  protected ParcelFileDescriptor getWallpaperFile(int which) {
    if (which == WallpaperManager.FLAG_SYSTEM && homeScreenImage != null) {
      return createParcelFileDescriptorFromBitmap(homeScreenImage, "home_wallpaper");
    } else if (which == WallpaperManager.FLAG_LOCK && lockScreenImage != null) {
      return createParcelFileDescriptorFromBitmap(lockScreenImage, "lock_screen_wallpaper");
    }
    return null;
  }

  /**
   * Gets a wallpaper file associated with {@code which}.
   *
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {WallpaperManager#FLAG_SYSTEM}
   * @param getCropped not used.
   * @return An open, readable file descriptor to the requested wallpaper image file; {@code null}
   *     if no such wallpaper is configured.
   */
  @Implementation(minSdk = BAKLAVA)
  protected ParcelFileDescriptor getWallpaperFile(int which, boolean getCropped) {
    return getWallpaperFile(which);
  }

  /** Returns whether the current wallpaper is backup eligible. */
  @Implementation(minSdk = BAKLAVA)
  protected boolean isWallpaperBackupEligible(int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenAllowBackup;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenAllowBackup;
    }
    return false;
  }

  /**
   * Returns the id of the current wallpaper associated with {@code which}. If there is no such
   * wallpaper configured, returns a negative number.
   */
  @Implementation
  protected int getWallpaperId(int which) {
    if (which == WallpaperManager.FLAG_LOCK) {
      return lockScreenId;
    } else if (which == WallpaperManager.FLAG_SYSTEM) {
      return homeScreenId;
    }
    return -1;
  }

  @Implementation
  protected boolean isSetWallpaperAllowed() {
    return isWallpaperAllowed;
  }

  public void setIsSetWallpaperAllowed(boolean allowed) {
    isWallpaperAllowed = allowed;
  }

  @Implementation
  protected boolean isWallpaperSupported() {
    return isWallpaperSupported;
  }

  public void setIsWallpaperSupported(boolean supported) {
    isWallpaperSupported = supported;
  }

  /**
   * Caches {@code bitmapData} in the memory based on {@code which}.
   *
   * @param bitmapData the input stream which contains a bitmap image to be cached in the memory
   * @param visibleCropHint not used
   * @param allowBackup whether the wallpaper is backup eligible
   * @param which either {@link WallpaperManager#FLAG_LOCK} or {WallpaperManager#FLAG_SYSTEM}
   * @return 0 if fails to cache. Otherwise, 1.
   */
  @Implementation
  protected int setStream(
      InputStream bitmapData, Rect visibleCropHint, boolean allowBackup, int which) {
    if ((which & (WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK)) == 0) {
      return 0;
    }
    setStreamInfo(bitmapData, allowBackup, which);
    setVisibleCropHint(visibleCropHint, which);
    return 1;
  }

  private static void setStreamInfo(InputStream bitmapData, boolean allowBackup, int which) {
    Bitmap decoded = BitmapFactory.decodeStream(bitmapData);
    if ((which & WallpaperManager.FLAG_LOCK) == WallpaperManager.FLAG_LOCK) {
      lockScreenImage = decoded;
      lockScreenId =
          ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM)
              ? -1
              : wallpaperId.incrementAndGet();
      lockScreenAllowBackup = allowBackup;
      wallpaperInfo = null;
    }
    if ((which & WallpaperManager.FLAG_SYSTEM) == WallpaperManager.FLAG_SYSTEM) {
      homeScreenImage = decoded;
      homeScreenId = wallpaperId.incrementAndGet();
      homeScreenAllowBackup = allowBackup;
      wallpaperInfo = null;
    }
  }

  private static void validateRect(Rect rect) {
    if (rect != null && rect.isEmpty()) {
      throw new IllegalArgumentException("visibleCrop rectangle must be valid and non-empty");
    }
  }

  /**
   * Sets a live wallpaper, {@code wallpaperService}, as the current wallpaper.
   *
   * <p>This only caches the live wallpaper info in the memory. Calling this will remove any
   * previously set static wallpaper.
   */
  @SystemApi
  @Implementation
  @RequiresPermission(permission.SET_WALLPAPER_COMPONENT)
  protected boolean setWallpaperComponent(ComponentName wallpaperService)
      throws IOException, XmlPullParserException {
    enforceWallpaperComponentPermission();

    Intent wallpaperServiceIntent = new Intent().setComponent(wallpaperService);
    List<ResolveInfo> resolveInfoList =
        RuntimeEnvironment.getApplication()
            .getPackageManager()
            .queryIntentServices(wallpaperServiceIntent, PackageManager.GET_META_DATA);
    if (resolveInfoList.size() != 1) {
      throw new IllegalArgumentException(
          "Can't locate the given wallpaper service: " + wallpaperService);
    }

    wallpaperInfo = new WallpaperInfo(RuntimeEnvironment.getApplication(), resolveInfoList.get(0));
    lockScreenImage = null;
    homeScreenImage = null;
    return true;
  }

  /**
   * Returns the information about the wallpaper if the current wallpaper is a live wallpaper
   * component. Otherwise, if the wallpaper is a static image, this returns null.
   */
  @Implementation
  protected WallpaperInfo getWallpaperInfo() {
    return wallpaperInfo;
  }

  @Implementation(minSdk = TIRAMISU)
  protected void setWallpaperDimAmount(@FloatRange(from = 0f, to = 1f) float dimAmount) {
    wallpaperDimAmount = MathUtils.saturate(dimAmount);
    allWallpaperDimAmounts.add(dimAmount);
  }

  /**
   * Returns a list of all dim amounts set from calls to setWallpaperDimAmount. This can be used to
   * verify that repeated calls to setWallpaperDimAmount are not done which can cause issues.
   */
  public List<Float> getAllWallpaperDimAmounts() {
    return Collections.unmodifiableList(allWallpaperDimAmounts);
  }

  @Implementation(minSdk = TIRAMISU)
  @FloatRange(from = 0f, to = 1f)
  protected float getWallpaperDimAmount() {
    return wallpaperDimAmount;
  }

  /** Returns all the invocation records to {@link WallpaperManager#sendWallpaperCommand} */
  public List<WallpaperCommandRecord> getWallpaperCommandRecords() {
    return Collections.unmodifiableList(wallpaperCommandRecords);
  }

  /**
   * Throws {@link SecurityException} if the caller doesn't have {@link
   * permission#SET_WALLPAPER_COMPONENT}.
   */
  private static void enforceWallpaperComponentPermission() {
    // Robolectric doesn't stimulate IPC calls. When this code is executed, it will still be running
    // in the caller process.
    if (RuntimeEnvironment.getApplication().checkSelfPermission(permission.SET_WALLPAPER_COMPONENT)
        != PackageManager.PERMISSION_GRANTED) {
      throw new SecurityException(
          "Permission " + permission.SET_WALLPAPER_COMPONENT + " isn't granted.");
    }
  }

  /**
   * Returns an open, readable file descriptor to the given {@code image} or {@code null} if there
   * is an {@link IOException}.
   */
  private static ParcelFileDescriptor createParcelFileDescriptorFromBitmap(
      Bitmap image, String fileName) {
    File tmpFile = new File(RuntimeEnvironment.getApplication().getCacheDir(), fileName);
    try (FileOutputStream fileOutputStream = new FileOutputStream(tmpFile)) {
      image.compress(CompressFormat.PNG, /* quality= */ 0, fileOutputStream);
      return ParcelFileDescriptor.open(tmpFile, ParcelFileDescriptor.MODE_READ_ONLY);
    } catch (IOException e) {
      Logger.error("Fail to close file output stream when reading wallpaper from file", e);
      return null;
    }
  }

  /** Represents an invocation record of {@link WallpaperManager#sendWallpaperCommand} */
  public static class WallpaperCommandRecord {
    /** The first parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final IBinder windowToken;

    /** The second parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final String action;

    /** The third parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final int x;

    /** The forth parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final int y;

    /** The fifth parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final int z;

    /** The sixth parameter of {@link WallpaperManager#sendWallpaperCommand} */
    public final Bundle extras;

    WallpaperCommandRecord(IBinder windowToken, String action, int x, int y, int z, Bundle extras) {
      this.windowToken = windowToken;
      this.action = action;
      this.x = x;
      this.y = y;
      this.z = z;
      this.extras = extras;
    }
  }

  @Resetter
  public static void reset() {
    lockScreenImage = null;
    homeScreenImage = null;
    lockScreenVisibleCropHint = null;
    homeScreenVisibleCropHint = null;
    if (lockScreenDescription != null) {
      ((WallpaperDescription) lockScreenDescription).getCropHints().clear();
      lockScreenDescription = null;
    }
    if (homeScreenDescription != null) {
      ((WallpaperDescription) homeScreenDescription).getCropHints().clear();
      homeScreenDescription = null;
    }
    isWallpaperAllowed = true;
    isWallpaperSupported = true;
    wallpaperInfo = null;
    wallpaperCommandRecords.clear();
    wallpaperId.set(0);
    lockScreenId = 0;
    homeScreenId = 0;
    lockScreenResId = 0;
    homeScreenResId = 0;
    wallpaperDimAmount = 0.0f;
    allWallpaperDimAmounts.clear();
  }
}
