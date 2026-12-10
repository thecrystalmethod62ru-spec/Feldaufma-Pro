package de.feldaufmass.pro;

/** A provisional map must never share storage with the previously saved map.
 * Scope IDs are durable; coordinate reconciliation is a separate operation. */
final class ArReferenceMapScope {
    static final String ORIGINAL="";
    static String manual(java.util.UUID id){
        if(id==null)throw new IllegalArgumentException("Referenz-ID fehlt");
        return "manual-"+id.toString();
    }
    static boolean provisional(String scope){
        return scope!=null&&scope.startsWith("manual-");
    }
    static String key(String project,String scope){
        if(project==null||project.isEmpty()||scope==null)throw new IllegalArgumentException("Referenz fehlt");
        if(scope.isEmpty())return "production:"+project;
        if(!scope.matches("manual-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("Ungültige Referenz-ID");
        // Separate prefix from the legacy production namespace.
        return "production-manual:"+scope+":"+project;
    }
}
