import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Compiles PlaybackSurface against a SurfaceView stub that declares the hidden window-stop callbacks. */
@CacheableTask
public abstract class CompilePlaybackSurfaceTask extends DefaultTask {
    public static final String STUB = """
            package android.view;
            import android.content.Context;
            public class SurfaceView extends ViewGroup {
                public static final int SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT = 2;
                public SurfaceView(Context context) { super(context); }
                public void setSurfaceLifecycle(int lifecycleStrategy) {}
                public void surfaceDestroyed() {}
                public void surfaceCreated(SurfaceControl.Transaction transaction) {}
                @Override protected void onWindowVisibilityChanged(int visibility) {}
                @Override protected void onDetachedFromWindow() {}
                @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {}
            }
            """;

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getSdkJar();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSource();

    @Input
    public abstract Property<String> getStub();

    @Input
    public abstract Property<String> getJavacPath();

    @OutputFile
    public abstract RegularFileProperty getOutputJar();

    @TaskAction
    public void compile() throws IOException, InterruptedException {
        File work = getTemporaryDir();
        File stripped = new File(work, "android-stripped.jar");
        File stubSource = new File(work, "stub/android/view/SurfaceView.java");
        File stubClasses = new File(work, "stub-classes");
        File classes = new File(work, "classes");
        Files.createDirectories(stubSource.getParentFile().toPath());
        Files.writeString(stubSource.toPath(), getStub().get());
        stripSurfaceView(getSdkJar().get().getAsFile(), stripped);
        compileUnit(stubClasses, List.of(stripped), stubSource);
        compileUnit(classes, List.of(stubClasses, stripped), getSource().get().getAsFile());
        File jar = getOutputJar().get().getAsFile();
        Files.createDirectories(jar.getParentFile().toPath());
        try (JarOutputStream output = new JarOutputStream(new BufferedOutputStream(Files.newOutputStream(jar.toPath())));
             var classesWalk = Files.walk(classes.toPath())) {
            classesWalk.filter(Files::isRegularFile).sorted(Comparator.naturalOrder()).forEach(path -> {
                String name = classes.toPath().relativize(path).toString().replace(File.separatorChar, '/');
                try {
                    output.putNextEntry(new JarEntry(name));
                    Files.copy(path, output);
                    output.closeEntry();
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            });
        }
    }

    private void compileUnit(File destination, List<File> classpath, File unit) throws IOException, InterruptedException {
        Files.createDirectories(destination.toPath());
        List<String> command = new ArrayList<>();
        command.add(getJavacPath().get());
        command.add("-encoding");
        command.add("UTF-8");
        command.add("-source");
        command.add("17");
        command.add("-target");
        command.add("17");
        command.add("-classpath");
        command.add(classpath.stream().map(File::getAbsolutePath).reduce((a, b) -> a + File.pathSeparator + b).orElse(""));
        command.add("-d");
        command.add(destination.getAbsolutePath());
        command.add(unit.getAbsolutePath());
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String log = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) throw new IllegalStateException("javac failed for " + unit.getName() + ":\n" + log);
    }

    private static void stripSurfaceView(File sdkJar, File stripped) throws IOException {
        try (ZipInputStream input = new ZipInputStream(new BufferedInputStream(Files.newInputStream(sdkJar.toPath())));
             ZipOutputStream output = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(stripped.toPath())))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (!entry.getName().equals("android/view/SurfaceView.class")) {
                    output.putNextEntry(new ZipEntry(entry.getName()));
                    input.transferTo(output);
                    output.closeEntry();
                }
                input.closeEntry();
            }
        }
    }
}
