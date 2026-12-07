package org.robolectric.internal.bytecode;

import static com.google.common.base.StandardSystemProperty.JAVA_CLASS_PATH;

import com.google.common.base.Strings;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.inject.Inject;
import org.robolectric.internal.ClassTracker;
import org.robolectric.util.PerfStatsCollector;

/**
 * Class loader that modifies the bytecode of Android classes to insert calls to Robolectric's
 * shadow classes.
 */
public class SandboxClassLoader extends URLClassLoader implements ClassTracker {
  // The directory where instrumented class files will be dumped
  private static final String DUMP_CLASSES_PROPERTY = "robolectric.dumpClassesDirectory";

  // Whether to log resources abd classes loaded from android-all jars.
  private static final boolean LOG_RESOURCE_USAGE = false;

  private static final AtomicInteger DUMP_CLASSES_COUNTER = new AtomicInteger();

  // A lookup takes time in proportion to the length of the class path, so a short class path is
  // left to the class loader and none of its jars are opened a second time.
  private static final int MINIMUM_INDEXED_CLASSPATH_ENTRIES = 300;

  private static final IndexedSystemClasspath SYSTEM_CLASSPATH =
      new IndexedSystemClasspath(
          JAVA_CLASS_PATH.value(),
          MINIMUM_INDEXED_CLASSPATH_ENTRIES,
          urls ->
              PerfStatsCollector.getInstance()
                  .measure("index system classpath", () -> ClasspathIndex.create(urls)),
          IndexedSystemClasspath.daemonThread());

  private final InstrumentationConfiguration config;
  private final ResourceProvider resourceProvider;
  private final ClassInstrumentor classInstrumentor;
  private final ClassNodeProvider classNodeProvider;
  private final String dumpClassesDirectory;
  // Set robolectric.cacheServiceLoaderResources=false if descriptor locations in the sandbox or its
  // parent class loader change. The cache stores URLs, so changes to the contents of an existing
  // descriptor remain visible.
  private final boolean cacheServiceLoaderResources =
      Boolean.parseBoolean(System.getProperty("robolectric.cacheServiceLoaderResources", "true"));
  private final Map<String, List<URL>> serviceLoaderResources = new HashMap<>();
  // Names that isClassLoaded found loaded. A class stays loaded for the life of its loader, and
  // Shadows.reset asks about the same classes after every test.
  private final Set<String> loadedClassNames = ConcurrentHashMap.newKeySet();
  // Whether the parent searches java.class.path, which is what SYSTEM_CLASSPATH describes.
  private final boolean parentIsSystemClassLoader;
  private boolean isClosed;

  /** Constructor for use by tests. */
  SandboxClassLoader(InstrumentationConfiguration config) {
    this(config, new UrlResourceProvider(), new ClassInstrumentor(new ShadowDecorator()));
  }

  @Inject
  public SandboxClassLoader(
      InstrumentationConfiguration config,
      ResourceProvider resourceProvider,
      ClassInstrumentor classInstrumentor) {
    this(
        Thread.currentThread().getContextClassLoader(),
        config,
        resourceProvider,
        classInstrumentor);
  }

  public SandboxClassLoader(
      ClassLoader erstwhileClassLoader,
      InstrumentationConfiguration config,
      ResourceProvider resourceProvider,
      ClassInstrumentor classInstrumentor) {
    // No URLs of its own: the parent already searches the class path, so the sandbox reads the
    // bytes of the classes it acquires through the parent and defines them itself. Listing the same
    // jars here would search the class path a second time on every miss and reopen every jar for
    // each new sandbox.
    super(new URL[0], erstwhileClassLoader);

    this.config = config;
    this.resourceProvider = resourceProvider;

    this.classInstrumentor = classInstrumentor;

    classNodeProvider =
        new ClassNodeProvider() {
          @Override
          protected byte[] getClassBytes(String internalClassName) throws ClassNotFoundException {
            return getByteCode(internalClassName);
          }
        };
    this.dumpClassesDirectory = System.getProperty(DUMP_CLASSES_PROPERTY, "");
    // Only the JDK's own system class loader is known to search java.class.path.
    this.parentIsSystemClassLoader =
        erstwhileClassLoader == ClassLoader.getSystemClassLoader()
            && System.getProperty("java.system.class.loader") == null;
    if (parentIsSystemClassLoader) {
      SYSTEM_CLASSPATH.startIndexing();
    }
  }

  @Override
  public Enumeration<URL> getResources(String name) throws IOException {
    if (!cacheServiceLoaderResources || !name.startsWith("META-INF/services/")) {
      return super.getResources(name);
    }
    synchronized (serviceLoaderResources) {
      if (isClosed) {
        return super.getResources(name);
      }
      List<URL> resources = serviceLoaderResources.get(name);
      if (resources == null) {
        resources = Collections.list(super.getResources(name));
        serviceLoaderResources.put(name, resources);
      }
      // Only the URLs are cached. Each ServiceLoader reads the descriptors through its own cursor.
      return Collections.enumeration(resources);
    }
  }

  @Override
  protected void addURL(URL url) {
    synchronized (serviceLoaderResources) {
      super.addURL(url);
      serviceLoaderResources.clear();
    }
  }

  @Override
  public URL getResource(String name) {
    if (config.shouldAcquireResource(name)) {
      return getResourceUrl(name);
    }

    // Some tools (e.g. Android Studio Coverage) load Android class files as resources to perform
    // instrumentation on them. If this occurs, we want to ensure to use the classes in android-all.
    // See https://github.com/robolectric/robolectric/issues/3023 for more details.
    URL fromLocal = getResourceUrl(name);
    if (fromLocal != null && name.endsWith(".class")) {
      // Remove the ".class" suffix and convert to fully qualified name.
      String className = name.substring(0, name.length() - 6).replace('/', '.');
      if (config.shouldAcquire(className)) {
        return fromLocal;
      }
    }

    URL fromParent = super.getResource(name);
    if (fromParent != null) {
      return fromParent;
    }
    return fromLocal;
  }

  /**
   * {@link Module#getResourceAsStream} looks up resources for classes in this loader's unnamed
   * module here rather than through {@link #getResource}. The sandbox has no URLs of its own, so
   * search the same places {@link #getResource} does. kotlin-reflect, for example, reads its
   * built-ins this way on JDK 9+.
   */
  @Override
  protected URL findResource(String moduleName, String name) throws IOException {
    if (moduleName == null) {
      return getResource(name);
    }
    return super.findResource(moduleName, name);
  }

  protected URL getResourceUrl(String name) {
    URL result = resourceProvider.getResource(name);
    if (LOG_RESOURCE_USAGE && result != null) {
      PerfStatsCollector.getInstance().incrementCount("SandboxClassLoader.getResource " + name);
    }
    return result;
  }

  private InputStream getClassBytesAsStreamPreferringLocalUrls(String className) {
    String resName = className.replace('.', '/') + ".class";
    InputStream fromUrlsClassLoader = resourceProvider.getResourceAsStream(resName);
    if (fromUrlsClassLoader != null) {
      if (LOG_RESOURCE_USAGE) {
        String packageName = className.replace('/', '.');
        int lastDotIndex = packageName.lastIndexOf('.');
        if (lastDotIndex != -1) {
          packageName = packageName.substring(0, lastDotIndex);
        }
        PerfStatsCollector.getInstance()
            .incrementCount("SandboxClassLoader.packageLoaded " + packageName);
      }
      return fromUrlsClassLoader;
    }
    InputStream fromAlternateClassLoader = getClassBytesFromAlternateClassLoader(resName);
    if (fromAlternateClassLoader != null) {
      return fromAlternateClassLoader;
    }
    if (parentIsSystemClassLoader) {
      InputStream fromSystemClasspath = SYSTEM_CLASSPATH.getResourceAsStream(resName);
      if (fromSystemClasspath != null) {
        return fromSystemClasspath;
      }
    }
    return super.getResourceAsStream(resName);
  }

  /**
   * This exists to be overridden by the simulator class loader. It allows the simulator class
   * loader to prefer classes from the deploy jar (e.g. compiled resource jars) over classes from
   * the runtime classpath.
   */
  protected InputStream getClassBytesFromAlternateClassLoader(String classResName) {
    return null;
  }

  @Override
  public Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
    synchronized (getClassLoadingLock(name)) {
      Class<?> loadedClass = findLoadedClass(name);
      if (loadedClass != null) {
        return loadedClass;
      }
      if (isClosed) {
        throw new ClassNotFoundException("This ClassLoader is closed");
      }
      if (config.shouldAcquire(name)) {
        loadedClass =
            PerfStatsCollector.getInstance()
                .measure("load sandboxed class", () -> maybeInstrumentClass(name));
      } else {
        loadedClass = getParent().loadClass(name);
      }

      if (resolve) {
        resolveClass(loadedClass);
      }

      return loadedClass;
    }
  }

  @Override
  public boolean isClassLoaded(String className) {
    if (className == null) {
      return false;
    }
    if (loadedClassNames.contains(className)) {
      return true;
    }
    if (findLoadedClass(className) == null) {
      return false;
    }
    loadedClassNames.add(className);
    return true;
  }

  private Class<?> maybeInstrumentClass(String className) throws ClassNotFoundException {
    byte[] classBytes = getByteCode(className);
    ClassDetails classDetails = new ClassDetails(classBytes);
    if (config.shouldInstrument(classDetails)) {
      classBytes = classInstrumentor.instrument(classDetails, config, classNodeProvider);
      maybeDumpClassBytes(classDetails, classBytes);
    }
    ensurePackage(className);
    return defineClass(className, classBytes, 0, classBytes.length);
  }

  private void maybeDumpClassBytes(ClassDetails classDetails, byte[] classBytes) {
    if (!Strings.isNullOrEmpty(dumpClassesDirectory)) {
      String outputClassName =
          classDetails.getName() + "-robo-instrumented-" + DUMP_CLASSES_COUNTER.getAndIncrement();
      Path path = Paths.get(dumpClassesDirectory, outputClassName + ".class");
      try {
        Files.write(path, classBytes);
      } catch (IOException e) {
        throw new AssertionError(e);
      }
    }
  }

  private byte[] getByteCode(String className) throws ClassNotFoundException {
    try (InputStream classBytesStream = getClassBytesAsStreamPreferringLocalUrls(className)) {
      if (classBytesStream == null) {
        throw new ClassNotFoundException(className);
      }

      return classBytesStream.readAllBytes();
    } catch (IOException e) {
      throw new ClassNotFoundException("couldn't load " + className, e);
    }
  }

  private void ensurePackage(final String className) {
    int lastDotIndex = className.lastIndexOf('.');
    if (lastDotIndex != -1) {
      String pckgName = className.substring(0, lastDotIndex);
      Package pckg = getPackage(pckgName);
      if (pckg == null) {
        definePackage(pckgName, null, null, null, null, null, null, null);
      }
    }
  }

  @Override
  public void close() throws IOException {
    synchronized (serviceLoaderResources) {
      try {
        super.close();
        resourceProvider.close();
      } finally {
        // A resource-provider failure can follow a successful URLClassLoader close.
        isClosed = true;
        serviceLoaderResources.clear();
      }
    }
  }
}
