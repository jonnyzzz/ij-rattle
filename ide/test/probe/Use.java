import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import com.intellij.openapi.vfs.*;
import java.nio.file.Path;

/** In the visible IDE: opens main.rt of the project and moves the caret, as a person does. */
public class Use implements StartupActivity.DumbAware {
  @Override public void runActivity(Project project) {
    if (ApplicationManager.getApplication().isHeadlessEnvironment()) return;
    ApplicationManager.getApplication().invokeLater(() -> {
      VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(project.getBasePath(), "main.rt"));
      Editor editor = FileEditorManager.getInstance(project).openTextEditor(new OpenFileDescriptor(project, file), true);
      ActionManager actions = ActionManager.getInstance();
      for (int i = 0; i < 3; i++) actions.tryToExecute(actions.getAction("EditorRight"), null, editor.getContentComponent(), "probe", true);
      System.err.println("The probe has used main.rt");
    });
  }
}
