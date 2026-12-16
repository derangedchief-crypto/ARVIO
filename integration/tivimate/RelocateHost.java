import java.io.File;
import java.util.Map;
import org.jf.dexlib2.DexFileFactory;
import org.jf.dexlib2.iface.DexFile;
import org.jf.dexlib2.iface.reference.StringReference;
import org.jf.dexlib2.immutable.reference.ImmutableStringReference;
import org.jf.dexlib2.rewriter.*;

/** Relocate package-valued strings, retaining every original class descriptor. */
public class RelocateHost {
    public static void main(String[] args) throws Exception {
        String old = "ar.tvplayer.tv", pkg = "com.arvio.tv.integration";
        Map<String, String> replacements = new java.util.HashMap<>();
        replacements.put(old, pkg);
        for (String suffix : new String[] {".fileprovider", ".androidx-startup",
                ".tivimatevpn.init", ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                ".reminders", ".settings", ".action.REMINDER"}) {
            replacements.put(old + suffix, pkg + suffix);
        }
        var container = DexFileFactory.loadDexContainer(new File(args[0]), null);
        File out = new File(args[1]);
        out.mkdirs();
        for (String entry : container.getDexEntryNames()) {
            DexFile dex = container.getEntry(entry).getDexFile();
            // Avoid rewriting DEX files that have no package-valued string references.
            boolean needed = false;
            for (var c : dex.getClasses()) for (var m : c.getMethods()) {
                if (m.getImplementation() == null) continue;
                for (var ins : m.getImplementation().getInstructions())
                    if (ins instanceof org.jf.dexlib2.iface.instruction.ReferenceInstruction r &&
                            r.getReference() instanceof StringReference s &&
                            replacements.containsKey(s.getString())) needed = true;
            }
            if (!needed) continue;
            DexRewriter rewriter = new DexRewriter(new RewriterModule() {
                @Override public Rewriter<org.jf.dexlib2.iface.instruction.Instruction> getInstructionRewriter(Rewriters r) {
                    return ins -> {
                        if (ins instanceof org.jf.dexlib2.iface.instruction.ReferenceInstruction ref &&
                                ref.getReference() instanceof StringReference s &&
                                replacements.containsKey(s.getString())) {
                            var value = new ImmutableStringReference(replacements.get(s.getString()));
                            if (ins instanceof org.jf.dexlib2.iface.instruction.formats.Instruction21c c)
                                return new org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c(
                                    c.getOpcode(), c.getRegisterA(), value);
                            if (ins instanceof org.jf.dexlib2.iface.instruction.formats.Instruction31c c)
                                return new org.jf.dexlib2.immutable.instruction.ImmutableInstruction31c(
                                    c.getOpcode(), c.getRegisterA(), value);
                            throw new IllegalStateException("Unexpected string instruction");
                        }
                        return ins;
                    };
                }
                @Override public Rewriter<org.jf.dexlib2.iface.value.EncodedValue> getEncodedValueRewriter(Rewriters r) {
                    return value -> {
                        if (value instanceof org.jf.dexlib2.iface.value.StringEncodedValue s &&
                                replacements.containsKey(s.getValue()))
                            return new org.jf.dexlib2.immutable.value.ImmutableStringEncodedValue(
                                replacements.get(s.getValue()));
                        return new EncodedValueRewriter(r).rewrite(value);
                    };
                }
            });
            DexFileFactory.writeDexFile(new File(out, entry).toString(),
                rewriter.getDexFileRewriter().rewrite(dex));
            System.out.println("Relocated package strings: " + entry);
        }
    }
}
