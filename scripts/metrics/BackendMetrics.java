import org.objectweb.asm.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import org.jetbrains.kotlin.cli.jvm.compiler.*;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.PsiElement;
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.*;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.objectweb.asm.signature.*;

/** Deterministic JVM metrics. Definitions and exclusions: docs/metrics.md. */
class BackendMetrics {
    static class Method {
        String name; int complexity = 1;
        Set<String> calls = new TreeSet<>(), fields = new TreeSet<>();
        Method(String n) { name = n; }
    }
    static class Cls {
        String name, component, source; boolean data, synthetic, iface;
        Set<String> deps = new TreeSet<>();
        Set<String> fields = new TreeSet<>();
        Map<String, Method> methods = new TreeMap<>();
        Map<String, Method> bodies = new TreeMap<>();
    }
    static final Map<String, Cls> classes = new TreeMap<>();
    static final List<Map<String,Object>> measurements = new ArrayList<>();
    static final Map<String,Integer> sourceWmc = new TreeMap<>();
    static final Map<String,Set<String>> sourceMethods = new TreeMap<>();
    static final Map<String,Set<String>> objectFields = new TreeMap<>();
    static final Map<String,Object> locations = new TreeMap<>();
    static int[] sourceComplexity(PsiElement node, PsiElement root, int depth) {
        if (node != root && node instanceof KtNamedFunction) return new int[]{0,0};
        boolean control = node instanceof KtIfExpression || node instanceof KtLoopExpression || node instanceof KtCatchClause;
        boolean branch = node instanceof KtWhenEntry entry && !entry.isElse();
        boolean logical = node instanceof KtBinaryExpression binary &&
            (binary.getOperationToken()==KtTokens.ANDAND || binary.getOperationToken()==KtTokens.OROR || binary.getOperationToken()==KtTokens.ELVIS);
        int count=(control||branch||logical)?1:0, next=depth+(control||branch?1:0), nesting=next;
        for(PsiElement child:node.getChildren()) {
            int[] c=sourceComplexity(child,root,next); count+=c[0]; nesting=Math.max(nesting,c[1]);
        }
        return new int[]{count,nesting};
    }
    static void source(Path backend) throws Exception {
        var disposable=Disposer.newDisposable();
        try {
            var environment=KotlinCoreEnvironment.createForProduction(disposable,new CompilerConfiguration(),EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var factory=new KtPsiFactory(environment.getProject(),false);
            for(String module:List.of("api","fns-common","integration-mocks")) {
                Path dir=backend.resolve(module+"/src/main/kotlin");
                try(var files=Files.walk(dir)) {
                    for(Path p:files.filter(x->x.toString().endsWith(".kt")).sorted().toList()) {
                        KtFile file=factory.createFile(p.getFileName().toString(),Files.readString(p));
                        for(KtClassOrObject owner:PsiTreeUtil.collectElementsOfType(file,KtClassOrObject.class)) {
                            if(owner.getFqName()!=null) {
                                long line=1+file.getText().substring(0,owner.getTextOffset()).chars().filter(ch->ch=='\n').count();
                                locations.put(owner.getFqName().asString(),Map.of("file",backend.relativize(p).toString(),"line",line));
                            }
                        }
                        for(KtNamedFunction fn:PsiTreeUtil.collectElementsOfType(file,KtNamedFunction.class)) {
                            if(fn.getBodyExpression()==null) continue;
                            var owner=PsiTreeUtil.getParentOfType(fn,KtClassOrObject.class);
                            long line=1+Files.readString(p).substring(0,fn.getTextOffset()).chars().filter(c->c=='\n').count();
                            String entity=module+":"+(fn.getFqName()==null ? backend.relativize(p)+":"+line+":"+fn.getName() : fn.getFqName().asString())+
                                "("+String.join(",",fn.getValueParameters().stream().map(v->v.getTypeReference()==null?"?":v.getTypeReference().getText().replace(" ","")).toList())+")";
                            if(fn.getParent() instanceof KtBlockExpression) entity+="@"+fn.getTextOffset();
                            locations.put(entity,Map.of("file",backend.relativize(p).toString(),"line",line));
                            String component=module+":"+file.getPackageFqName().asString();
                            int[] result=sourceComplexity(fn,fn,0);
                            add(component,entity,"complexity",result[0]+1,"paths");
                            add(component,entity,"nesting",result[1],"levels");
                            if(owner!=null && owner.getFqName()!=null && fn.getParent() instanceof KtClassBody) {
                                sourceWmc.merge(owner.getFqName().asString(),result[0]+1,Integer::sum);
                                sourceMethods.computeIfAbsent(owner.getFqName().asString(),k->new TreeSet<>()).add(fn.getName());
                            }
                        }
                        for(KtProperty property:PsiTreeUtil.collectElementsOfType(file,KtProperty.class)) {
                            var owner=PsiTreeUtil.getParentOfType(property,KtClassOrObject.class);
                            if(owner instanceof KtObjectDeclaration object && !object.isCompanion()
                                && owner.getFqName()!=null && property.getParent() instanceof KtClassBody
                                && !property.hasModifier(KtTokens.CONST_KEYWORD))
                                objectFields.computeIfAbsent(owner.getFqName().asString(),k->new TreeSet<>()).add(property.getName());
                        }
                    }
                }
            }
        } finally { Disposer.dispose(disposable); }
    }
    static void type(Cls c, Type t) {
        if (t.getSort() == Type.ARRAY) type(c, t.getElementType());
        else if (t.getSort() == Type.OBJECT) c.deps.add(t.getInternalName());
        else if (t.getSort() == Type.METHOD) {
            type(c, t.getReturnType()); for (Type a : t.getArgumentTypes()) type(c, a);
        }
    }
    static void read(Path path, String module) throws IOException {
        Cls c = new Cls();
        new ClassReader(Files.readAllBytes(path)).accept(new ClassVisitor(Opcodes.ASM9) {
            public void visit(int v, int access, String name, String sig, String parent, String[] interfaces) {
                c.name = name; c.component = module + ":" + name.substring(0, name.lastIndexOf('/')).replace('/', '.');
                c.synthetic = (access & Opcodes.ACC_SYNTHETIC) != 0 || name.contains("$");
                c.iface = (access & Opcodes.ACC_INTERFACE) != 0;
                signature(c,sig);
                if (parent != null) c.deps.add(parent); c.deps.addAll(Arrays.asList(interfaces));
            }
            public void visitSource(String source, String debug) { c.source = source; }
            public FieldVisitor visitField(int access, String n, String desc, String sig, Object value) {
                c.fields.add(n); signature(c,sig); type(c, Type.getType(desc)); return null;
            }
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] exceptions) {
                type(c, Type.getMethodType(desc));
                signature(c,sig);
                if (name.equals("copy") && desc.endsWith("L" + c.name + ";")) c.data = true;
                boolean included = (access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_ABSTRACT)) == 0
                    && !name.startsWith("<") && !accessor(c,name,desc)
                    && !Set.of("equals", "hashCode", "toString").contains(name)
                    && declared(c,name);
                Method m = new Method(name + desc); c.bodies.put(m.name,m);
                if (included) c.methods.put(m.name, m);
                return new MethodVisitor(Opcodes.ASM9) {
                    public void visitTypeInsn(int op, String t) { if (!t.startsWith("[")) c.deps.add(t); }
                    public void visitFieldInsn(int op, String owner, String field, String d) {
                        c.deps.add(owner); type(c, Type.getType(d));
                        if (owner.equals(c.name) && (op == Opcodes.GETFIELD || op == Opcodes.PUTFIELD)) m.fields.add(field);
                        if (owner.equals(c.name) && op == Opcodes.GETSTATIC
                            && objectFields.getOrDefault(c.name.replace('/','.'),Set.of()).contains(field.replaceFirst("\\$delegate$","")))
                            m.fields.add(field);
                    }
                    public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        c.deps.add(owner); type(c, Type.getMethodType(d));
                        if (!n.startsWith("<")) m.calls.add(owner + "#" + n + d);
                    }
                    public void visitJumpInsn(int op, Label label) {
                        if (op != Opcodes.GOTO && op != Opcodes.JSR) m.complexity++;
                    }
                    public void visitTableSwitchInsn(int min, int max, Label d, Label... labels) { m.complexity += labels.length; }
                    public void visitLookupSwitchInsn(Label d, int[] keys, Label[] labels) { m.complexity += keys.length; }
                    public void visitLdcInsn(Object value) { if (value instanceof Type t) type(c, t); }
                    public void visitInvokeDynamicInsn(String n,String d,Handle bootstrap,Object... args) {
                        type(c,Type.getMethodType(d));
                        for(Object arg:args) {
                            if(arg instanceof Type t) type(c,t);
                            if(arg instanceof Handle h) {
                                c.deps.add(h.getOwner()); type(c,Type.getType(h.getDesc()));
                                if(h.getTag()>=Opcodes.H_INVOKEVIRTUAL && !h.getName().startsWith("<"))
                                    m.calls.add(h.getOwner()+"#"+h.getName()+h.getDesc());
                                if(h.getTag()==Opcodes.H_GETFIELD && h.getOwner().equals(c.name)) m.fields.add(h.getName());
                            }
                        }
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES);
        classes.put(c.name, c);
    }
    static boolean accessor(Cls c,String name,String desc) {
        for(String field:c.fields) {
            String cap=Character.toUpperCase(field.charAt(0))+field.substring(1);
            if((name.equals("get"+cap)||name.equals(field)&&field.startsWith("is")) && Type.getArgumentTypes(desc).length==0) return true;
            if(name.equals("set"+cap)&&Type.getArgumentTypes(desc).length==1&&Type.getReturnType(desc).equals(Type.VOID_TYPE)) return true;
        }
        return false;
    }
    static void signature(Cls c,String sig) {
        if(sig!=null) new SignatureReader(sig).accept(new SignatureVisitor(Opcodes.ASM9) {
            public void visitClassType(String name) { c.deps.add(name); }
        });
    }
    static String canonical(String name) { return name.split("\\$", 2)[0]; }
    static boolean declared(Cls c,String name) {
        var names=sourceMethods.getOrDefault(c.name.replace('/','.'),Set.of());
        return names.contains(name) || names.contains(name.replaceFirst("\\$[A-Za-z_][A-Za-z0-9_]*$",""));
    }
    /** Lambda/accessor bodies contribute to their source caller, never as separate responsibilities. */
    static Method effective(Cls c,Method method) {
        Method result=new Method(method.name);
        Deque<String> pending=new ArrayDeque<>(); Set<String> seen=new HashSet<>();
        pending.add(method.name);
        while(!pending.isEmpty()) {
            String name=pending.removeFirst(); if(!seen.add(name)) continue;
            Method body=c.bodies.get(name); if(body==null) body=c.methods.get(name);
            if(body==null) continue;
            result.fields.addAll(body.fields);
            for(String call:body.calls) {
                if(call.startsWith(c.name+"#")) {
                    String target=call.substring(c.name.length()+1);
                    if(c.bodies.containsKey(target)) pending.add(target);
                    if(c.methods.containsKey(target)) result.calls.add(call);
                } else result.calls.add(call);
            }
        }
        return result;
    }
    static int lcom(Cls c) {
        Map<String, Set<String>> graph = new TreeMap<>();
        for (String n : c.methods.keySet()) graph.put(n, new TreeSet<>());
        var methods=c.methods.values().stream().map(m->effective(c,m)).toList();
        for (Method a : methods) for (Method b : methods) {
            if (!Collections.disjoint(a.fields,b.fields) || a.calls.contains(c.name+"#"+b.name) || b.calls.contains(c.name+"#"+a.name)) {
                graph.get(a.name).add(b.name); graph.get(b.name).add(a.name);
            }
        }
        return components(graph, false).size();
    }
    // Tarjan SCC for cycles; undirected connected components for LCOM4.
    static List<List<String>> components(Map<String, Set<String>> graph, boolean cyclesOnly) {
        List<List<String>> out = new ArrayList<>(); Map<String,Integer> idx = new HashMap<>(), low = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>(); Set<String> active = new HashSet<>(); int[] n = {0};
        for (String v : graph.keySet()) if (!idx.containsKey(v)) tarjan(v,graph,idx,low,stack,active,n,out);
        if (cyclesOnly) out.removeIf(x -> x.size()<2); return out;
    }
    static void tarjan(String v, Map<String,Set<String>> g, Map<String,Integer> idx, Map<String,Integer> low,
                       Deque<String> stack, Set<String> active, int[] n, List<List<String>> out) {
        idx.put(v,n[0]); low.put(v,n[0]++); stack.push(v); active.add(v);
        for (String w : g.getOrDefault(v,Set.of())) {
            if (!idx.containsKey(w)) { tarjan(w,g,idx,low,stack,active,n,out); low.put(v,Math.min(low.get(v),low.get(w))); }
            else if (active.contains(w)) low.put(v,Math.min(low.get(v),idx.get(w)));
        }
        if (low.get(v).equals(idx.get(v))) {
            List<String> group = new ArrayList<>(); String w;
            do { w=stack.pop(); active.remove(w); group.add(w); } while (!w.equals(v));
            Collections.sort(group); out.add(group);
        }
    }
    static void add(String c, String e, String metric, double value, String unit) {
        measurements.add(Map.of("component",c,"entity",e,"metric",metric,"value",value,"unit",unit));
    }
    static String json(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r")+"\"";
        if (value instanceof Map<?,?> m) return "{"+String.join(",",m.entrySet().stream().map(e->json(e.getKey().toString())+":"+json(e.getValue())).toList())+"}";
        if (value instanceof Collection<?> c) return "["+String.join(",",c.stream().map(BackendMetrics::json).toList())+"]";
        return value.toString();
    }
    public static void main(String[] args) throws Exception {
        if(args.length==1 && args[0].equals("--self-test")) { selfTest(); return; }
        Path root=Path.of(args[0]);
        source(root);
        for (String module : List.of("api","fns-common","integration-mocks")) {
            Path dir=root.resolve(module+"/build/classes/kotlin/main");
            if (!Files.isDirectory(dir)) throw new IOException("Compile classes first: "+dir);
            try (var files=Files.walk(dir)) {
                for (Path p : files.filter(p->p.toString().endsWith(".class")).sorted().toList()) read(p,module);
            }
        }
        // Fold generated nested classes into their owning source class for the dependency graph.
        for (Cls c : new ArrayList<>(classes.values())) if (c.name.contains("$")) {
            Cls parent=classes.get(canonical(c.name)); if (parent!=null) parent.deps.addAll(c.deps);
        }
        Map<String, Set<String>> graph=new TreeMap<>(); List<Map<String,String>> edges=new ArrayList<>();
        for (Cls c : classes.values()) if (!c.synthetic) graph.put(c.component,new TreeSet<>());
        for (Cls c : classes.values()) if (!c.synthetic) {
            Set<String> deps=new TreeSet<>();
            for(String d:c.deps) { String canon=canonical(d); if(classes.containsKey(canon)&&!canon.equals(c.name)) deps.add(canon); }
            for (String d : deps) { String target=classes.get(d).component;
                if (!target.equals(c.component)) { graph.get(c.component).add(target); edges.add(Map.of("from",c.component,"to",target)); }
            }
            if (!c.data && !c.iface && !c.methods.isEmpty()) {
                String name=c.name.replace('/','.');
                add(c.component,name,"cbo",deps.size(),"classes");
                add(c.component,name,"lcom4",lcom(c),"components");
                Set<String> response=new TreeSet<>();
                for(Method raw:c.methods.values()) {
                    Method m=effective(c,raw);
                    response.add(c.name+"#"+m.name);
                    m.calls.stream().filter(x->classes.containsKey(canonical(x.split("#",2)[0]))).forEach(response::add);
                }
                add(c.component,name,"rfc",response.size(),"methods");
                if(sourceWmc.containsKey(name)) add(c.component,name,"wmc",sourceWmc.get(name),"paths");
            }
        }
        for (String c : graph.keySet()) {
            long ca=graph.values().stream().filter(x->x.contains(c)).count(); int ce=graph.get(c).size();
            add("backend",c,"ca",ca,"components"); add("backend",c,"ce",ce,"components");
            if(ca+ce>0) add("backend",c,"instability",ce/(double)(ca+ce),"ratio");
        }
        List<Map<String,String>> violations=new ArrayList<>();
        for(var edge:edges) if ((edge.get("from").startsWith("fns-common:")&&!edge.get("to").startsWith("fns-common:")) ||
            (edge.get("from").startsWith("integration-mocks:")&&edge.get("to").startsWith("api:"))) {
            violations.add(Map.of("from",edge.get("from"),"to",edge.get("to"),"rule","backend-module-boundaries"));
        }
        add("backend","project","architecture.violations",violations.size(),"violations");
        var cycles=components(graph,true); add("backend","project","cycles",cycles.size(),"cycles");
        add("backend","project","classes",classes.values().stream().filter(c->!c.synthetic).count(),"classes");
        Path output=Path.of(args[1]); Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output,json(Map.of("measurements",measurements,"details",Map.of("edges",edges,"cycles",cycles,"violations",violations,"locations",locations))));
    }
    static Cls lambdaFixture() throws IOException {
        String name="example/LambdaService";
        sourceMethods.put(name.replace('/','.'),Set.of("first","second","independent"));
        ClassWriter writer=new ClassWriter(0);
        writer.visit(Opcodes.V21,Opcodes.ACC_PUBLIC,name,null,"java/lang/Object",null);
        for(String field:List.of("shared","other")) writer.visitField(Opcodes.ACC_PRIVATE,field,"I",null,null).visitEnd();
        var first=writer.visitMethod(Opcodes.ACC_PUBLIC,"first","()V",null,null);
        first.visitCode(); first.visitVarInsn(Opcodes.ALOAD,0);
        first.visitInvokeDynamicInsn("run","(L"+name+";)Ljava/lang/Runnable;",
            new Handle(Opcodes.H_INVOKESTATIC,"java/lang/invoke/LambdaMetafactory","metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",false),
            Type.getMethodType("()V"),new Handle(Opcodes.H_INVOKESTATIC,name,"first$lambda$0","(L"+name+";)V",false),Type.getMethodType("()V"));
        first.visitInsn(Opcodes.POP); first.visitInsn(Opcodes.RETURN); first.visitMaxs(1,1); first.visitEnd();
        for(String method:List.of("second","independent","first$lambda$0")) {
            boolean lambda=method.contains("$lambda$");
            var body=writer.visitMethod(lambda?Opcodes.ACC_PRIVATE|Opcodes.ACC_STATIC:Opcodes.ACC_PUBLIC,
                method,lambda?"(L"+name+";)V":"()V",null,null);
            body.visitCode(); body.visitVarInsn(Opcodes.ALOAD,0);
            body.visitFieldInsn(Opcodes.GETFIELD,name,method.equals("independent")?"other":"shared","I");
            body.visitInsn(Opcodes.POP); body.visitInsn(Opcodes.RETURN); body.visitMaxs(1,1); body.visitEnd();
        }
        // Neither enum support methods nor a field-initializer lambda are source functions.
        for(String method:List.of("values","valueOf","getEntries","mapper$lambda$0")) {
            var body=writer.visitMethod(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,method,"()V",null,null);
            body.visitCode();body.visitInsn(Opcodes.RETURN);body.visitMaxs(0,0);body.visitEnd();
        }
        writer.visitEnd();
        Path file=Files.createTempFile("sigma-metric-fixture-",".class");
        try { Files.write(file,writer.toByteArray());read(file,"fixture");return classes.remove(name); }
        finally { Files.deleteIfExists(file);sourceMethods.remove(name.replace('/','.')); }
    }
    static void selfTest() throws IOException {
        Cls c=new Cls(); c.name="example/Service";
        Method a=new Method("a()V"), b=new Method("b()V");
        a.fields.add("a"); b.fields.add("b"); c.methods.put(a.name,a);c.methods.put(b.name,b);
        if(lcom(c)!=2) throw new AssertionError("Disconnected responsibilities must have LCOM4=2");
        a.calls.add(c.name+"#"+b.name);
        if(lcom(c)!=1) throw new AssertionError("Calls must connect LCOM4 graph");
        Cls lambda=lambdaFixture();
        if(lambda.methods.size()!=3 || lcom(lambda)!=2)
            throw new AssertionError("Lambda must connect source callers; a real independent method must remain disconnected");
        var response=effective(lambda,lambda.methods.get("first()V"));
        if(!response.fields.equals(Set.of("shared")) || response.calls.stream().anyMatch(x->x.contains("$lambda$")))
            throw new AssertionError("Compiler lambda bodies must contribute fields without becoming source responses");
        lambda.methods.remove("independent()V");
        if(lcom(lambda)!=1) throw new AssertionError("Two functions sharing state through a lambda must have LCOM4=1");
        if(declared(lambda,"values") || declared(lambda,"getEntries")) throw new AssertionError("Enum support is not source behavior");
        String objectName="example/Singleton";
        sourceMethods.put(objectName.replace('/','.'),Set.of("first","second","independent"));
        objectFields.put(objectName.replace('/','.'),Set.of("state"));
        ClassWriter objectWriter=new ClassWriter(0);
        objectWriter.visit(Opcodes.V21,Opcodes.ACC_PUBLIC,objectName,null,"java/lang/Object",null);
        objectWriter.visitField(Opcodes.ACC_PRIVATE|Opcodes.ACC_STATIC,"state","I",null,null).visitEnd();
        objectWriter.visitField(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC|Opcodes.ACC_FINAL,"VERSION","I",null,1).visitEnd();
        for(String name:List.of("first","second","independent")) {
            var method=objectWriter.visitMethod(Opcodes.ACC_PUBLIC,name,"()V",null,null);
            method.visitCode();
            if(!name.equals("independent")) {
                method.visitFieldInsn(Opcodes.GETSTATIC,objectName,"state","I");method.visitInsn(Opcodes.POP);
            }
            method.visitFieldInsn(Opcodes.GETSTATIC,objectName,"VERSION","I");method.visitInsn(Opcodes.POP);
            method.visitInsn(Opcodes.RETURN);method.visitMaxs(1,1);method.visitEnd();
        }
        objectWriter.visitEnd();
        Path objectFile=Files.createTempFile("sigma-object-fixture-",".class");
        try {
            Files.write(objectFile,objectWriter.toByteArray());read(objectFile,"fixture");
            Cls object=classes.remove(objectName);
            if(lcom(object)!=2 || object.methods.get("independent()V").fields.contains("VERSION"))
                throw new AssertionError("Singleton state must connect methods; a constant must not connect independent behavior");
        } finally {
            Files.deleteIfExists(objectFile);sourceMethods.remove(objectName.replace('/','.'));objectFields.remove(objectName.replace('/','.'));
        }
        Method helper=new Method("helper()V"); helper.fields.add("a"); helper.calls.add(c.name+"#helper()V");
        c.bodies.put(helper.name,helper);a.calls.add(c.name+"#helper()V");
        if(!effective(c,a).fields.contains("a")) throw new AssertionError("Recursive helpers must terminate and retain fields");
        Map<String,Set<String>> graph=new TreeMap<>();
        graph.put("a",Set.of("b"));graph.put("b",Set.of("a","c"));graph.put("c",Set.of());
        if(!components(graph,true).equals(List.of(List.of("a","b")))) throw new AssertionError("SCC != connectivity");
        var disposable=Disposer.newDisposable();
        try {
            var env=KotlinCoreEnvironment.createForProduction(disposable,new CompilerConfiguration(),EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var fn=new KtPsiFactory(env.getProject(),false).createFunction("fun f(x: Boolean) { val text=\"if (a && b)\"; val nested={ if(x) 1 else 0 }; if(x && text.isNotEmpty()) println(text) }");
            int[] result=sourceComplexity(fn,fn,0);
            if(result[0]+1!=4 || result[1]!=1) throw new AssertionError("PSI complexity must ignore strings and include Kotlin scope lambdas");
        } finally { Disposer.dispose(disposable); }
        System.out.println("Backend metric definitions: self-tests passed");
    }
}
