import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.lang.model.element.Modifier;
import javax.tools.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** JDK 21 source tool. Run from repo root with java tools/ApiCatalog.java. No game classpath needed. */
public final class ApiCatalog {
    private final StringBuilder markdown=new StringBuilder("# Lord Era API\n");
    private final StringBuilder index=new StringBuilder();
    private DocTrees docs;
    private CompilationUnitTree unit;
    private String path;

    public static void main(String[] args) throws Exception {
        var root=Path.of("src/main/java/com/gaodynasty/gdynworld/api");
        var dest=Path.of("build/api-catalog");
        var compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null) throw new IllegalStateException("JDK 21 required");
        var errors=new DiagnosticCollector<JavaFileObject>();
        var catalog=new ApiCatalog();
        try(var files=compiler.getStandardFileManager(errors,Locale.ROOT,StandardCharsets.UTF_8);
            var walk=Files.walk(root)) {
            var sources=walk.filter(f->f.toString().endsWith(".java")).sorted().toList();
            var task=(JavacTask)compiler.getTask(null,files,errors,List.of("-proc:none"),null,
                    files.getJavaFileObjectsFromPaths(sources));
            catalog.docs=DocTrees.instance(task);
            for(var unit:task.parse()) {
                catalog.unit=unit;
                catalog.path=Path.of("").toAbsolutePath().relativize(Path.of(unit.getSourceFile().toUri())).toString().replace('\\','/');
                for(var decl:unit.getTypeDecls()) if(decl instanceof ClassTree c && visible(c.getModifiers(),false))
                    catalog.type(unit.getPackageName().toString(),c);
            }
        }
        for(var diagnostic:errors.getDiagnostics()) if(diagnostic.getKind()==Diagnostic.Kind.ERROR)
            throw new IllegalStateException(diagnostic.toString());
        Files.createDirectories(dest);
        Files.writeString(dest.resolve("API.md"),catalog.markdown);
        Files.writeString(dest.resolve("symbols.jsonl"),catalog.index);
    }

    private static boolean visible(ModifiersTree modifiers,boolean implicit) {
        var flags=modifiers.getFlags();
        return !flags.contains(Modifier.PRIVATE) && (implicit || flags.contains(Modifier.PUBLIC) || flags.contains(Modifier.PROTECTED));
    }

    private void type(String parent,ClassTree type) {
        String owner=parent+"."+type.getSimpleName();
        boolean implicit=type.getKind()==Tree.Kind.INTERFACE || type.getKind()==Tree.Kind.ANNOTATION_TYPE;
        markdown.append("\n## ").append(owner).append("\n");
        String parameters=type.getTypeParameters().isEmpty()?"":type.getTypeParameters().stream()
                .map(Object::toString).collect(Collectors.joining(", ","<",">"));
        String base=type.getExtendsClause()==null?"":" extends "+type.getExtendsClause();
        String interfaces=type.getImplementsClause().isEmpty()?"":(implicit?" extends ":" implements ")+
                type.getImplementsClause().stream().map(Object::toString).collect(Collectors.joining(", "));
        emit(owner,type,type.getSimpleName().toString(),type.getKind().name().toLowerCase(Locale.ROOT)+" "+
                type.getSimpleName()+parameters+base+interfaces);
        for(var member:type.getMembers()) {
            if(member instanceof MethodTree method && visible(method.getModifiers(),implicit)) {
                String name=method.getReturnType()==null?type.getSimpleName().toString():method.getName().toString();
                String result=method.getReturnType()==null?"":method.getReturnType()+" ";
                String params=method.getParameters().stream().map(Object::toString).collect(Collectors.joining(", "));
                String generic=method.getTypeParameters().isEmpty()?"":method.getTypeParameters().stream()
                        .map(Object::toString).collect(Collectors.joining(", ","<","> "));
                emit(owner,member,name,method.getModifiers()+generic+result+name+"("+params+")");
            } else if(member instanceof VariableTree field) {
                if(visible(field.getModifiers(),implicit))
                    emit(owner,member,field.getName().toString(),field.getModifiers().toString()+field.getType()+" "+field.getName());
                else if(type.getKind()==Tree.Kind.RECORD && !field.getModifiers().getFlags().contains(Modifier.STATIC))
                    emit(owner,member,field.getName().toString(),field.getType()+" "+field.getName()+"()");
            }
        }
        for(var member:type.getMembers()) if(member instanceof ClassTree nested && visible(nested.getModifiers(),implicit))
            type(owner,nested);
    }

    private void emit(String owner,Tree tree,String name,String signature) {
        var pos=docs.getSourcePositions().getStartPosition(unit,tree);
        long line=pos<0?0:unit.getLineMap().getLineNumber(pos);
        String doc=Objects.toString(docs.getDocComment(TreePath.getPath(unit,tree)),"").strip();
        signature=signature.replaceAll("\\s+"," ").strip();
        markdown.append("\n`").append(signature.replace('`',' ')).append("` [source](../../")
                .append(path).append("#L").append(line).append(")\n");
        if(!doc.isEmpty()) markdown.append("\n").append(doc).append("\n");
        index.append("{\"owner\":").append(quote(owner)).append(",\"name\":").append(quote(name))
                .append(",\"signature\":").append(quote(signature)).append(",\"doc\":").append(quote(doc))
                .append(",\"file\":").append(quote(path)).append(",\"line\":").append(line).append("}\n");
    }

    private static String quote(String text) {
        var out=new StringBuilder("\"");
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(c=='"' || c=='\\') out.append('\\').append(c);
            else if(c<32) out.append(String.format("\\u%04x",(int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
