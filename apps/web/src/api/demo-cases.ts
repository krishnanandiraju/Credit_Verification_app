import type { CaseStatus, Finding, Outcome, VerificationOutcome } from "./types";

/**
 * Made-up field and desk checks for the five loan types in section 3 of docs/Loan_Lifecycle_Audit_and_Verification.pdf.
 * People, companies, agencies and results are invented. The API has none of these checks yet.
 */
interface Kind { label: string; mode: string; assignee: string; days: number; findings: (c: Subject) => [string, string, string?][] }
export interface Subject { name: string; address: string; amount: number; branch: string }
const lakh = (n: number) => `₹${new Intl.NumberFormat("en-IN").format(Math.round(n / 1000) * 1000)}`;

/** Each finding is [point, application says, report found]; the third part is left out when both agree. */
export const KINDS = {
  RESIDENCE_VISIT: { label: "Residence visit", mode: "Field visit", assignee: "Field agency A", days: 2, findings: (c) => [["Address", c.address], ["Person met", c.name], ["Occupancy", "Lives there"], ["Years at address", "6 years"]] },
  WORKPLACE_VISIT: { label: "Workplace visit", mode: "Field visit", assignee: "Field agency A", days: 3, findings: (c) => [["Workplace", `Sample Industries, ${c.branch}`], ["Office open and staffed", "Yes"], ["Applicant known there", "Yes"]] },
  EMPLOYMENT: { label: "Employment check", mode: "Phone and email", assignee: "Bank verification desk", days: 2, findings: () => [["Employer", "Sample Industries"], ["Designation", "Senior technician"], ["Time in job", "5 years 2 months"]] },
  INCOME_PAPERS: { label: "Income papers", mode: "Desk check", assignee: "Bank verification desk", days: 1, findings: () => [["Net monthly pay, salary slip", "₹78,450"], ["Salary credit, bank statement", "₹78,450"], ["Existing EMIs", "₹12,000"]] },
  CONTACT_PROOF: { label: "Phone and address proof", mode: "Desk check", assignee: "Bank verification desk", days: 1, findings: (c) => [["Name on address proof", c.name], ["Address on proof", c.address], ["Mobile number answers", "Yes"]] },
  PREMISES_VISIT: { label: "Business premises visit", mode: "Field visit", assignee: "Field agency B", days: 3, findings: () => [["Business exists at address", "Yes"], ["Activity seen", "Yes"], ["Staff", "18"], ["Stock", "₹42,00,000"]] },
  PROMOTER_BACKGROUND: { label: "Promoter background", mode: "Desk check", assignee: "Bank verification desk", days: 3, findings: () => [["Wilful defaulter list", "Not listed"], ["Court cases", "None"], ["Criminal record", "None"], ["Linked companies", "None in default"]] },
  TURNOVER: { label: "Turnover: bank, GST and tax", mode: "Desk check", assignee: "Bank verification desk", days: 3, findings: () => [["Yearly sales", "₹3,10,00,000"], ["GST returns filed", "All 12 months"], ["Income tax returns", "3 years filed"]] },
  TRADE_REFERENCES: { label: "Trade references", mode: "Phone", assignee: "Bank verification desk", days: 2, findings: () => [["Supplier 1 pays on time", "Yes"], ["Buyer 1 relationship", "4 years"]] },
  TITLE_SEARCH: { label: "Legal title search", mode: "Legal check", assignee: "Empanelled advocate 2", days: 7, findings: () => [["Owner on record", "Seller named in the agreement"], ["Earlier loans on the property", "None"], ["Approved building plan", "Yes"]] },
  PROPERTY_VALUATION: { label: "Property valuation", mode: "Technical valuation", assignee: "Empanelled valuer 1", days: 5, findings: (c) => [["Market value", lakh(c.amount * 1.4)], ["Built-up area", "860 sq ft"], ["Construction stage", "Complete"]] },
  VEHICLE_PAPERS: { label: "RC, invoice and insurance", mode: "Desk check", assignee: "Bank verification desk", days: 1, findings: () => [["Owner on RC", "Seller named in the invoice"], ["Chassis number on RC and invoice", "Same"], ["Insurance", "Valid"], ["Loan marked on RC", "None"]] },
  VEHICLE_VALUATION: { label: "Used vehicle valuation", mode: "Technical valuation", assignee: "Empanelled valuer 3", days: 2, findings: (c) => [["Market value", lakh(c.amount * 1.25)], ["Distance driven", "31,000 km"], ["Condition", "Good"]] },
  INSTITUTION: { label: "Institution and course", mode: "Desk check", assignee: "Bank verification desk", days: 3, findings: () => [["Institution approved", "Yes"], ["Course approved", "Yes"], ["Job placement rate", "80%"]] },
  ADMISSION_PAPERS: { label: "Admission, fees and marksheets", mode: "Desk check", assignee: "Bank verification desk", days: 2, findings: (c) => [["Admission letter", "Genuine"], ["Total fees", lakh(c.amount * 1.1)], ["Class 12 marks", "84%"]] },
  CO_APPLICANT: { label: "Co-applicant checks", mode: "Field and desk check", assignee: "Field agency A", days: 3, findings: (c) => [["Residence", c.address], ["Net monthly income", "₹64,000"], ["Identity papers", "Match"]] },
} satisfies Record<string, Kind>;
export type VerificationKind = keyof typeof KINDS;

export const CHECKS_FOR: Record<string, VerificationKind[]> = {
  PERSONAL_LOAN: ["RESIDENCE_VISIT", "EMPLOYMENT", "INCOME_PAPERS", "CONTACT_PROOF"],
  BUSINESS_LOAN: ["PREMISES_VISIT", "PROMOTER_BACKGROUND", "TURNOVER", "TRADE_REFERENCES", "TITLE_SEARCH", "PROPERTY_VALUATION"],
  HOME_LOAN: ["RESIDENCE_VISIT", "WORKPLACE_VISIT", "TITLE_SEARCH", "PROPERTY_VALUATION"],
  VEHICLE_LOAN: ["VEHICLE_PAPERS", "VEHICLE_VALUATION", "RESIDENCE_VISIT", "EMPLOYMENT"],
  EDUCATION_LOAN: ["INSTITUTION", "ADMISSION_PAPERS", "CO_APPLICANT"],
};
export function findingsFor(kind: VerificationKind, s: Subject, story?: Story): Finding[] {
  const rows = story?.findings?.[kind] ?? KINDS[kind].findings(s);
  return rows.map(([item, application, report]) => ({ item, application, report: report ?? application, match: report === undefined }));
}

export interface Story {
  key: string;
  name: string;
  gender: "M" | "F";
  dateOfBirth: string;
  product: string;
  amount: number;
  branch: string;
  address: string;
  status: CaseStatus;
  score: number;
  details: [string, string][];
  documents: [string, string[]][];
  findings?: Partial<Record<VerificationKind, [string, string, string?][]>>;
  /** Results already recorded. Checks left out are waiting for the verifier. */
  results: Partial<Record<VerificationKind, [VerificationOutcome, string]>>;
  proposal?: { outcome: Outcome; codes: string[]; notes: string; sanctioned?: string };
}
const ok: [VerificationOutcome, string] = ["POSITIVE", "Report matches the application"];

/** One application for each loan type, each at a different stage. Order here is the order at the top of the queue. */
export const STORIES: Story[] = [
  {
    key: "personal", name: "Kiran Wagh", gender: "M", dateOfBirth: "1991-06-14", product: "PERSONAL_LOAN", amount: 450000, branch: "Kothrud",
    address: "Flat 7, Sample Heights, Kothrud, Pune", status: "AWAITING_CONSENT", score: 768,
    details: [["Purpose", "Sister's wedding"], ["Term", "36 months"], ["Employer", "Sample Engineering Works"], ["Declared net pay", "₹62,400 a month"]],
    documents: [["SALARY_SLIP", ["Employee: Kiran Wagh", "Employer: Sample Engineering Works", "Net pay: ₹62,400"]], ["BANK_STATEMENT", ["Account holder: Kiran Wagh", "Salary credit 1 Dec: ₹62,400", "Salary credit 1 Nov: ₹62,400"]]],
    findings: {
      EMPLOYMENT: [["Employer", "Sample Engineering Works"], ["Designation", "Shift supervisor"], ["Time in job", "4 years 3 months"]],
      INCOME_PAPERS: [["Net monthly pay, salary slip", "₹62,400"], ["Salary credit, bank statement", "₹62,400"], ["Existing EMIs", "₹6,500"]],
    },
    results: {},
  },
  {
    key: "business", name: "Nilesh Gokhale", gender: "M", dateOfBirth: "1979-02-03", product: "BUSINESS_LOAN", amount: 8500000, branch: "Kolhapur",
    address: "Bungalow 4, Sample Colony, Kolhapur", status: "IN_PROGRESS", score: 731,
    details: [["Business", "Sample Precision Parts Pvt Ltd"], ["Purpose", "New machines"], ["Term", "60 months"], ["Declared yearly sales", "₹3,10,00,000"], ["Security", "Factory shed, Kolhapur"]],
    documents: [["GST_RETURN", ["Business: Sample Precision Parts Pvt Ltd", "Sales, last 12 months: ₹1,94,00,000"]], ["PROPERTY_PAPER", ["Property: Factory shed, Kolhapur", "Owner: Sample Precision Parts Pvt Ltd"]]],
    findings: {
      PROMOTER_BACKGROUND: [["Wilful defaulter list", "Not listed"], ["Court cases", "None", "2 open cheque-bounce cases"], ["Criminal record", "None"], ["Linked companies", "None in default", "1 company with an overdue loan"]],
      TURNOVER: [["Yearly sales", "₹3,10,00,000", "₹1,94,00,000 in GST returns"], ["GST returns filed", "All 12 months", "9 of 12 months"], ["Income tax returns", "3 years filed"]],
    },
    results: { PREMISES_VISIT: ok, TRADE_REFERENCES: ok, TITLE_SEARCH: ok, PROPERTY_VALUATION: ok },
  },
  {
    key: "housing", name: "Sneha Kelkar", gender: "F", dateOfBirth: "1986-11-22", product: "HOME_LOAN", amount: 4800000, branch: "Pune Main",
    address: "12, Sample Lane, Sadashiv Peth, Pune", status: "READY_FOR_DECISION", score: 782,
    details: [["Purpose", "Buy a resale flat"], ["Term", "240 months"], ["Property", "Flat 302, Sample Residency, Pune"], ["Price", "₹64,00,000"], ["Declared net pay", "₹1,38,000 a month"]],
    documents: [["PROPERTY_PAPER", ["Agreement for sale", "Flat 302, Sample Residency, Pune", "Price: ₹64,00,000"]], ["SALARY_SLIP", ["Employee: Sneha Kelkar", "Net pay: ₹1,38,000"]]],
    findings: {
      TITLE_SEARCH: [["Owner on record", "Seller named in the agreement"], ["Earlier loans on the property", "None", "Seller's 2017 mortgage not released"], ["Approved building plan", "Yes"]],
      PROPERTY_VALUATION: [["Market value", "₹64,00,000", "₹61,50,000"], ["Built-up area", "860 sq ft"], ["Construction stage", "Complete"]],
    },
    results: { RESIDENCE_VISIT: ok, WORKPLACE_VISIT: ok, TITLE_SEARCH: ["NEGATIVE", "The seller's earlier mortgage is still on record"], PROPERTY_VALUATION: ["POSITIVE", "Value is slightly lower but still covers the loan"] },
  },
  {
    key: "vehicle", name: "Farhan Mulla", gender: "M", dateOfBirth: "1994-08-09", product: "VEHICLE_LOAN", amount: 620000, branch: "Satara",
    address: "Plot 21, Sample Nagar, Satara", status: "PENDING_APPROVAL", score: 716,
    details: [["Vehicle", "Used car, 2021 model"], ["Seller", "Private seller"], ["Price", "₹7,25,000"], ["Term", "60 months"], ["Employer", "Sample Logistics"]],
    documents: [["RC_BOOK", ["Vehicle: Used car, 2021 model", "Owner: seller named in the invoice"]], ["VEHICLE_INSURANCE", ["Policy: valid until 31 Aug 2027"]], ["VALUATION_CERTIFICATE", ["Market value: ₹5,10,000", "Distance driven: 96,000 km"]]],
    findings: { VEHICLE_VALUATION: [["Market value", "₹7,25,000", "₹5,10,000"], ["Distance driven", "41,000 km", "96,000 km"], ["Condition", "Good", "Average"]] },
    results: { VEHICLE_PAPERS: ok, RESIDENCE_VISIT: ok, EMPLOYMENT: ok, VEHICLE_VALUATION: ["REFER", "Market value is below the loan amount"] },
    proposal: { outcome: "APPROVE", codes: ["POLICY_EXCEPTION"], notes: "Existing member with a good repayment record." },
  },
  {
    key: "education", name: "Tanvi Salunkhe", gender: "F", dateOfBirth: "2008-01-30", product: "EDUCATION_LOAN", amount: 750000, branch: "Pune Main",
    address: "8, Sample Society, Hadapsar, Pune", status: "DECIDED", score: 744,
    details: [["Course", "B.Tech, 4 years"], ["Institution", "Sample Institute of Technology"], ["Total fees", "₹8,20,000"], ["Co-applicant", "Mahesh Salunkhe, father"], ["Repayment starts", "6 months after the course"]],
    documents: [["ADMISSION_LETTER", ["Student: Tanvi Salunkhe", "Course: B.Tech, 4 years", "Sample Institute of Technology"]], ["FEE_STRUCTURE", ["Total fees: ₹8,20,000"]], ["MARKSHEET", ["Student: Tanvi Salunkhe", "Class 12: 88%"]]],
    findings: {
      ADMISSION_PAPERS: [["Admission letter", "Genuine"], ["Total fees", "₹8,20,000"], ["Class 12 marks", "88%"]],
      CO_APPLICANT: [["Residence", "8, Sample Society, Hadapsar, Pune"], ["Net monthly income", "₹71,000"], ["Identity papers", "Match"]],
    },
    results: { INSTITUTION: ok, ADMISSION_PAPERS: ok, CO_APPLICANT: ok },
    proposal: { outcome: "APPROVE", codes: [], notes: "Admission confirmed and the father's income covers the EMI.", sanctioned: "Within branch limit and all checks are positive." },
  },
];
