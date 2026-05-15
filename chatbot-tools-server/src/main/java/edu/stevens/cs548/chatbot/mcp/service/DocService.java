package edu.stevens.cs548.chatbot.mcp.service;

import jakarta.inject.Singleton;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jboss.logging.Logger;

@Singleton
public class DocService {

    private static final Map<String, String> DOCS;

    static {
        DOCS = new HashMap<>();
        DOCS.put("deposition.md", "This deposition covers the testimony of Angela Smith, P.E.");
        DOCS.put("report.pdf", "The report details the state of a 20m condenser tower.");
        DOCS.put("financials.docx", "These financials outline the project's budget and expenditures.");
        DOCS.put("outlook.pdf", "This document presents the projected future performance of the system.");
        DOCS.put("plan.md", "The plan outlines the steps for the project's implementation.");
        DOCS.put("spec.txt", "These specifications define the technical requirements for the equipment.");
        DOCS.put("long-report.md", "Quarterly Status Report on the Condenser Tower Retrofit Project\n\nThis report provides a comprehensive update on the condenser tower retrofit project currently underway at the Eastfield Processing Facility. The project was initiated in response to recurring efficiency losses observed during peak summer operations over the past three fiscal years. The original condenser tower, installed in 2007, had reached the end of its expected service life and was showing signs of accelerated corrosion along the lower tube bundles and shell-side baffles.\n\nThe engineering team completed the detailed design phase in late January and submitted final construction drawings to the permitting authority on February 3rd. Permit approval was received on February 28th with no conditions or revisions required. Structural steel fabrication began on March 10th at the offsite fabrication yard. The fabricator reported that all primary structural members, including the tower support ring, cross-bracing assemblies, and baseplate anchor assemblies, were completed and shipped to the site by March 31st.\n\nDemolition of the existing condenser tower began on April 7th following completion of the lockout and tagout procedures and full isolation of all process connections. The demolition crew removed the upper shell section and tube bundle assemblies over a period of five working days. Hazardous material abatement was required for legacy gasket materials containing regulated fibers and was completed by a licensed abatement contractor on April 14th. All waste manifests were filed with the state environmental agency within the required reporting window.\n\nFoundation work for the new tower commenced on April 21st. The geotechnical report confirmed that the existing pile foundations were adequate to support the increased dead load of the new tower, which is approximately twelve percent heavier than the original unit due to upgraded metallurgy and thicker tube walls. The civil contractor poured the new equipment pad on April 25th and post-pour testing confirmed compressive strength values well above the minimum specification of 4000 psi at 28 days.\n\nMechanical erection of the new condenser tower is scheduled to begin in the first week of May. The tower shell sections, tube bundles, and internal baffle assemblies have arrived on site and are staged in the laydown area. The project team has coordinated with the operations department to schedule a full plant outage window from May 12th through May 23rd to allow for tie-in of the new process piping, instrumentation, and electrical connections. Startup and commissioning activities, including hydrostatic testing, leak detection, and initial performance verification, are planned for the last week of May.\n\nThe project budget currently stands at approximately 2.3 million dollars against an approved budget of 2.5 million dollars. The remaining contingency of 200 thousand dollars is considered adequate to cover foreseeable risks including potential weather delays during the erection phase and any minor field fit-up modifications. No change orders have been issued to date. The project schedule shows a projected completion date of May 30th, which is two days ahead of the original baseline schedule.\n\nKey risks identified going forward include the possibility of extended wet weather during the erection window, potential delivery delays for specialty instrumentation components sourced from overseas suppliers, and coordination challenges during the tie-in outage given the compressed schedule. Mitigation measures include pre-staged weather protection enclosures, expedited shipping arrangements for critical instruments, and daily coordination meetings between the construction, operations, and commissioning teams throughout the outage period.");
    }

    private final Logger logger;

    public DocService(Logger logger) {
        this.logger = logger;
    }

    public List<String> listDocuments() {
        return DOCS.keySet().stream().toList();
    }

    public String getDocument(String docId) {
        synchronized(DOCS) {
            return DOCS.get(docId);
        }
    }

    public String editDocument(String docId, String oldStr, String newStr) {
        synchronized (DOCS) {
            String content = DOCS.get(docId);
            if (content != null) {
                content = content.replace(oldStr, newStr);
                DOCS.put(docId, content);
            }
            return content;
        }
    }

    private static final String FORMAT_PROMPT = """
                Your goal is to reformat a document to be written with markdown syntax.
            
                The id of the document you need to reformat is:
                <documentId>
                {docId}
                </documentId>
            
                Add in headers, bullet points, tables, etc as necessary. Feel free to add in extra text, but don't change the meaning of the report.
                Use the 'editDocument' tool to edit the document. After the document has been edited, respond with the final version of the doc. Don't explain your changes.
            
            """;

    public String formatPrompt() {
        return FORMAT_PROMPT;
    }

    // TODO Write a prompt to summarize a doc
    private static final String SUMMARIZE_PROMPT = """
            Your goal is to produce a concise summary of a document.

            The id of the document you need to summarize is:
            <documentId>
            {docId}
            </documentId>

            Use the 'readDocument' tool to read the contents of the document. Then write a clear, concise summary that captures the main points and key details. Keep the summary to a few short paragraphs. Don't add information that isn't in the document.
            """;

    public String summarizePrompt() {
        return SUMMARIZE_PROMPT;
    }
}
