import com.intellij.codeInsight.completion.CodeCompletionHandlerBase;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.codeInsight.lookup.impl.LookupImpl;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationsManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Opens a file at a line, waits, and saves what the window shows. See make.py. */
public class Shot implements StartupActivity.DumbAware {
    private static final int WIDTH = 1280, HEIGHT = 800, SCALE = 2;

    @Override
    public void runActivity(Project project) {
        String file = System.getenv("SHOT_FILE"), out = System.getenv("SHOT_OUT");
        if (file == null || out == null) return;
        int line = Integer.parseInt(System.getenv("SHOT_LINE"));
        int wait = Integer.parseInt(System.getenv("SHOT_WAIT")) * 1000;
        DumbService.getInstance(project).runWhenSmart(() -> ApplicationManager.getApplication().invokeLater(() -> {
            JFrame frame = WindowManager.getInstance().getFrame(project);
            frame.setExtendedState(JFrame.NORMAL);
            frame.setSize(WIDTH, HEIGHT);
            for (String id : ToolWindowManager.getInstance(project).getToolWindowIds()) {
                ToolWindowManager.getInstance(project).getToolWindow(id).hide();
            }
            var target = LocalFileSystem.getInstance().refreshAndFindFileByPath(file);
            var editor = FileEditorManager.getInstance(project).openTextEditor(new OpenFileDescriptor(project, target, line - 1, 0), true);
            editor.getScrollingModel().scrollTo(new LogicalPosition(line - 1, 0), ScrollType.CENTER);
            Timer timer = new Timer(wait, event -> {
                for (var shown : NotificationsManager.getNotificationsManager().getNotificationsOfType(Notification.class, project)) shown.expire();
                for (var shown : NotificationsManager.getNotificationsManager().getNotificationsOfType(Notification.class, null)) shown.expire();
                // The balloons fade out
                Timer last = new Timer(2000, later -> save(frame, editor, new File(out)));
                last.setRepeats(false);
                String behind = System.getenv("SHOT_COMPLETE");
                if (behind != null) {
                    var document = editor.getDocument();
                    int start = document.getLineStartOffset(line - 1);
                    editor.getCaretModel().moveToOffset(document.getText().indexOf(behind, start) + behind.length());
                    new CodeCompletionHandlerBase(CompletionType.BASIC).invokeCompletion(project, editor);
                }
                last.start();
            });
            timer.setRepeats(false);
            timer.start();
        }));
    }

    private static void save(JFrame frame, Editor editor, File out) {
        try {
            var content = frame.getRootPane();
            var image = new BufferedImage(content.getWidth() * SCALE, content.getHeight() * SCALE, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            graphics.scale(SCALE, SCALE);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            content.paint(graphics);
            // The list of completion is in a window of its own
            if (LookupManager.getActiveLookup(editor) instanceof LookupImpl lookup) {
                var list = lookup.getComponent();
                var place = SwingUtilities.convertPoint(editor.getContentComponent(), editor.visualPositionToXY(editor.offsetToVisualPosition(lookup.getLookupStart())), content);
                graphics.translate(place.x, place.y + editor.getLineHeight());
                list.paint(graphics);
            } else if (System.getenv("SHOT_COMPLETE") != null) throw new IllegalStateException("No completion is shown");
            graphics.dispose();
            ImageIO.write(image, "png", out);
        } catch (Exception problem) {
            throw new RuntimeException(problem);
        }
    }
}
