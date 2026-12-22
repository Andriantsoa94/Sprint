import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.*;

import com.google.gson.Gson;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import annotation.API;
import annotation.Auth;
import util.ApplicationContext;
import util.AuthChecker;
import util.ControllerFactory;
import util.MethodExecutor;
import util.ModelAndView;
import util.SessionMap;
import util.UploadFichier;
import util.UrlMethod;

@MultipartConfig
public class ProcessRequest extends HttpServlet {

    private final Gson gson = new com.google.gson.GsonBuilder()
            .registerTypeAdapter(java.time.LocalDate.class,
                    (com.google.gson.JsonSerializer<java.time.LocalDate>)
                            (date, type, ctx) -> new com.google.gson.JsonPrimitive(date.toString()))
            .create();
    private HashMap<UrlMethod, Method> urlMap;
    private String prefix;
    private String surfix;
    private String authKey;
    private Map<String, SessionMap> sessions;
    private Map<Class<?>, Object> controllerInstances;
    private String roleKey;

    @SuppressWarnings("unchecked")
    @Override
    public void init() throws ServletException {
        ServletContext context = getServletContext();
        this.urlMap = (HashMap<UrlMethod, Method>) context.getAttribute("urlMap");
        this.prefix = context.getInitParameter("view-prefix");
        this.surfix = context.getInitParameter("view-suffix");
        this.authKey = (String) context.getAttribute("authKey");
        UploadFichier.setDossier(chargerDossierUpload(context));
        this.sessions = (Map<String, SessionMap>) context.getAttribute("sessions");
        this.controllerInstances = (Map<Class<?>, Object>) context.getAttribute("controllerInstances");
        this.roleKey = (String) context.getAttribute("roleKey");
    }

    private String chargerDossierUpload(ServletContext context) throws ServletException {
        try (InputStream in = context.getResourceAsStream("/WEB-INF/upload.properties")) {
            if (in == null) {
                return null;
            }
            Properties props = new Properties();
            props.load(in);
            String dossier = props.getProperty("upload.dir");
            if (dossier == null || dossier.isEmpty()) {
                return null;
            }
            String cheminReel = context.getRealPath(dossier);
            return cheminReel != null ? cheminReel : dossier;
        } catch (IOException e) {
            throw new ServletException("Impossible de lire /WEB-INF/upload.properties", e);
        }
    }

    protected void processRequest(HttpServletRequest req, HttpServletResponse res)
            throws ServletException, IOException {

        String url = req.getRequestURI();
        String route = url.substring(req.getContextPath().length());
        String output = route.substring(route.lastIndexOf('/') + 1);

        if (output.endsWith(".html")) {
            String cheminPhysique = getServletContext().getRealPath("/" + output);
            File fichier = new File(cheminPhysique);

            if (fichier.exists()) {
                res.setContentType("text/html;charset=UTF-8");
                Files.copy(fichier.toPath(), res.getOutputStream());
                return;
            } else {
                res.sendError(404, "Fichier introuvable");
                return;
            }
        }

        String httpMethod = req.getMethod();
        UrlMethod cle = new UrlMethod(route, httpMethod);

        Method method = (urlMap != null) ? urlMap.get(cle) : null;

        if (method == null) {
            res.setContentType("text/plain;charset=UTF-8");
            PrintWriter out = res.getWriter();
            out.println("Aucune methode trouvee pour l'URL : " + url + " et la Methode : " + httpMethod);
            out.println("");
            out.println("URLs disponibles :");

            if (urlMap != null) {
                for (UrlMethod u : urlMap.keySet()) {
                    Method m = urlMap.get(u);
                    out.println(u.getMethod() + " " + u.getUrl() + "    " + m.getDeclaringClass().getName() + "."
                            + m.getName() + "()");
                }
            }
            return;
        }

        Auth auth = AuthChecker.findAuth(method);
        if (auth != null) {
            if (!AuthChecker.estConnecte(req, authKey)) {
                refuser(res, method, HttpServletResponse.SC_UNAUTHORIZED, "non connecte",
                        "Acces refuse : vous devez etre connecte");
                return;
            }
            if (!AuthChecker.hasAnyRole(req, roleKey, auth.value())) {
                refuser(res, method, HttpServletResponse.SC_FORBIDDEN, "role non autorise",
                        "Acces refuse : role requis " + Arrays.toString(auth.value()));
                return;
            }
        }

        try {
            ApplicationContext appContext = (ApplicationContext) getServletContext().getAttribute("MY_FRAMEWORK_CONTEXT");
            Object controller = ControllerFactory.getControllerInstance(method.getDeclaringClass(), controllerInstances, appContext);
            Object obj = MethodExecutor.execute(method, controller, req, sessions);

            if (method.isAnnotationPresent(API.class)) {
                res.setContentType("application/json;charset=UTF-8");
                PrintWriter out = res.getWriter();
                out.print(gson.toJson(obj));
                return;
            }

            if (obj instanceof ModelAndView) {
                ModelAndView mv = (ModelAndView) obj;
                Map<String, Object> map = mv.getModel();

                for (Map.Entry<String, Object> mm : map.entrySet()) {
                    req.setAttribute(mm.getKey(), mm.getValue());
                }
                String path = this.prefix + mv.getView() + this.surfix;
                RequestDispatcher requestDispatcher = req.getRequestDispatcher(path);
                requestDispatcher.forward(req, res);
                return;
            }

            res.setContentType("text/plain;charset=UTF-8");
            PrintWriter out = res.getWriter();
            out.println("URL     : " + url);
            out.println("Methode : " + method.getName() + "()");
            out.println("Execution de :" + method);
            out.println("Resultat : " + obj);

        } catch (Exception e) {
            res.setContentType("text/plain;charset=UTF-8");
            PrintWriter out = res.getWriter();
            out.println("Erreur lors de l'execution du methode :" + e);
        }
    }

    private void refuser(HttpServletResponse res, Method method, int status, String erreurJson, String message)
            throws IOException {
        res.setStatus(status);
        if (method.isAnnotationPresent(API.class)) {
            res.setContentType("application/json;charset=UTF-8");
            res.getWriter().print(gson.toJson(Map.of("erreur", erreurJson)));
        } else {
            res.setContentType("text/plain;charset=UTF-8");
            res.getWriter().println(message);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse res)
            throws ServletException, IOException {
        processRequest(req, res);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse res)
            throws ServletException, IOException {
        processRequest(req, res);
    }
}
