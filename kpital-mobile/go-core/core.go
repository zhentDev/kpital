package core

import (
	"bytes"
	"errors"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"kpital.mobile/core/models"
	"kpital.mobile/core/parser"
)

// Config holds user credentials and endpoints for Kpital API.
type Config struct {
	ApiUrl        string `json:"apiUrl"`        // e.g., "https://titanes-portfolio-backend.onrender.com"
	WebhookSecret string `json:"webhookSecret"` // optional secret header
	UserToken     string `json:"userToken"`     // optional Supabase auth bearer token
	AutoSync      bool   `json:"autoSync"`      // whether to sync instantly over HTTP
}

// ProcessResult is the response structure exposed cleanly to Java/Kotlin.
type ProcessResult struct {
	Success      bool    `json:"success"`
	Parsed       bool    `json:"parsed"`
	Bank         string  `json:"bank"`
	Amount       float64 `json:"amount"`
	Currency     string  `json:"currency"`
	Description  string  `json:"description"`
	Account      string  `json:"account"`
	TxType       string  `json:"txType"` // "debit", "credit", "yield_payout", "balance_digest"
	CardLast4    string  `json:"cardLast4"`
	ErrorMessage string  `json:"errorMessage"`
	IsIgnored    bool    `json:"isIgnored"`
	IgnoreReason string  `json:"ignoreReason"`
	IsBalance    bool    `json:"isBalance"`
}

const (
	SupabaseRestUrl = "https://ixnidzllqwbkexsrmgwz.supabase.co/rest/v1"
	SupabaseAnonKey = "sb_publishable_4Gbn-hZLX764m-gz-LAhRg_914uGNIR"
	DefaultOwnerId  = "usr_9487dd2209d2"
)

var (
	cfgLock sync.RWMutex
	appConfig = Config{
		ApiUrl:   "https://titanes-portfolio-backend.onrender.com",
		AutoSync: true,
	}
	httpClient = &http.Client{
		Timeout: 30 * time.Second,
	}
	fastDialogClient = &http.Client{
		Timeout: 4 * time.Second,
	}
	parserEngine = parser.NewEngine()
)

// InitConfig configures the mobile engine from Android/iOS.
func InitConfig(apiUrl, webhookSecret, userToken string, autoSync bool) {
	cfgLock.Lock()
	defer cfgLock.Unlock()

	if apiUrl != "" {
		appConfig.ApiUrl = strings.TrimRight(apiUrl, "/")
	}
	appConfig.WebhookSecret = webhookSecret
	appConfig.UserToken = userToken
	appConfig.AutoSync = autoSync
}

// ProcessNotification takes a push notification intercepted by Android/iOS
// parses it in Go, extracts all financial details, and syncs it with Kpital.
func ProcessNotification(packageName, title, text string, timestampMs int64) *ProcessResult {
	res := &ProcessResult{
		Success:  false,
		Currency: "COP",
	}

	if title == "" && text == "" {
		res.ErrorMessage = "Empty notification title and text"
		return res
	}

	rawTime := time.Now()
	if timestampMs > 0 {
		rawTime = time.UnixMilli(timestampMs)
	}

	rawNotif := models.RawNotification{
		PackageName: packageName,
		Title:       title,
		Text:        text,
		Timestamp:   rawTime,
	}

	// 1. Run through the specialized Colombian banking regex parser
	parsedTx, err := parserEngine.Parse(rawNotif)
	if err != nil {
		if errors.Is(err, parser.ErrIgnoredNotification) {
			res.Success = true
			res.Parsed = false
			res.IsIgnored = true
			res.IgnoreReason = "Informational, security or promotional notification ignored"
			return res
		}
		res.ErrorMessage = fmt.Sprintf("Parser error: %v", err)
		return res
	}

	if parsedTx == nil {
		res.ErrorMessage = "Notification does not match supported bank transaction patterns"
		return res
	}

	if parsedTx.IsInformational {
		res.Success = true
		res.Parsed = false
		res.IsIgnored = true
		res.IsBalance = (parsedTx.Type == models.TypeBalanceDigest || parsedTx.Category == models.CategoryBalanceDigest)
		res.IgnoreReason = string(parsedTx.Category)
		res.Bank = parsedTx.Bank
		res.Amount = 0
		res.TxType = string(parsedTx.Type)
		res.Description = parsedTx.Description
		res.Account = parsedTx.Account
		return res
	}

	res.Parsed = true
	res.Bank = parsedTx.Bank
	res.Amount = parsedTx.Amount
	res.Currency = parsedTx.Currency
	res.Description = parsedTx.Description
	res.Account = parsedTx.Account
	res.TxType = string(parsedTx.Type)

	// Extract last 4 card digits if present
	if strings.Contains(parsedTx.Account, "*") {
		parts := strings.Split(parsedTx.Account, "*")
		if len(parts) > 1 {
			res.CardLast4 = parts[len(parts)-1]
		}
	}

	// 2. Dispatch to Kpital Backend via Webhook / REST if autoSync is active
	cfgLock.RLock()
	currentCfg := appConfig
	cfgLock.RUnlock()

	if currentCfg.AutoSync && currentCfg.ApiUrl != "" {
		sendErr := syncTransactionToBackend(currentCfg, rawNotif, parsedTx)
		if sendErr != nil {
			res.ErrorMessage = fmt.Sprintf("Parsed OK, but backend sync failed: %v", sendErr)
			// Return parsed data so Android can cache it locally for retry
			res.Success = false
			return res
		}
	}

	res.Success = true
	return res
}

// ProcessNotificationJSON is a helper that returns a JSON string for easy Android JNI interop.
func ProcessNotificationJSON(packageName, title, text string, timestampMs int64) string {
	res := ProcessNotification(packageName, title, text, timestampMs)
	bytes, err := json.Marshal(res)
	if err != nil {
		return `{"success":false,"errorMessage":"JSON marshal error"}`
	}
	return string(bytes)
}

// ParseNotificationJSON parses the push notification text without immediately sending it,
// allowing Android to display the interactive pocket picker dialog to the user.
func ParseNotificationJSON(packageName, title, text string, timestampMs int64) string {
	res := &ProcessResult{
		Success:  false,
		Currency: "COP",
	}

	if title == "" && text == "" {
		res.ErrorMessage = "Empty notification title and text"
		bytes, _ := json.Marshal(res)
		return string(bytes)
	}

	rawTime := time.Now()
	if timestampMs > 0 {
		rawTime = time.UnixMilli(timestampMs)
	}

	rawNotif := models.RawNotification{
		PackageName: packageName,
		Title:       title,
		Text:        text,
		Timestamp:   rawTime,
	}

	parsedTx, err := parserEngine.Parse(rawNotif)
	if err != nil {
		if errors.Is(err, parser.ErrIgnoredNotification) {
			res.Success = true
			res.Parsed = false
			res.IsIgnored = true
			res.IgnoreReason = "Informational, security or promotional notification ignored"
			bytes, _ := json.Marshal(res)
			return string(bytes)
		}
		res.ErrorMessage = fmt.Sprintf("Parser error: %v", err)
		bytes, _ := json.Marshal(res)
		return string(bytes)
	}

	if parsedTx == nil {
		res.ErrorMessage = "Notification does not match supported bank transaction patterns"
		bytes, _ := json.Marshal(res)
		return string(bytes)
	}

	if parsedTx.IsInformational {
		res.Success = true
		res.Parsed = false
		res.IsIgnored = true
		res.IsBalance = (parsedTx.Type == models.TypeBalanceDigest || parsedTx.Category == models.CategoryBalanceDigest)
		res.IgnoreReason = string(parsedTx.Category)
		res.Bank = parsedTx.Bank
		res.Amount = 0
		res.TxType = string(parsedTx.Type)
		res.Description = parsedTx.Description
		res.Account = parsedTx.Account
		bytes, _ := json.Marshal(res)
		return string(bytes)
	}

	res.Success = true
	res.Parsed = true
	res.Bank = parsedTx.Bank
	res.Amount = parsedTx.Amount
	res.Currency = parsedTx.Currency
	res.Description = parsedTx.Description
	res.Account = parsedTx.Account
	res.TxType = string(parsedTx.Type)

	if strings.Contains(parsedTx.Account, "*") {
		parts := strings.Split(parsedTx.Account, "*")
		if len(parts) > 1 {
			res.CardLast4 = parts[len(parts)-1]
		}
	}

	bytes, _ := json.Marshal(res)
	return string(bytes)
}

// SendTransactionToBackend dispatches transaction and selected pocket to Kpital (legacy compatibility).
func SendTransactionToBackend(bank, account, description, txType string, amount float64, rawText string) string {
	return SendTransactionWithRubroToBackend(bank, account, description, txType, amount, rawText, "", "", "")
}

type fiEntity struct {
	ID   string `json:"id"`
	Name string `json:"name"`
}

type fiAccount struct {
	ID        string                 `json:"id"`
	EntityID  string                 `json:"entity_id"`
	Name      string                 `json:"name"`
	Balance   float64                `json:"balance"`
	Currency  string                 `json:"currency"`
	ExtraJSON map[string]interface{} `json:"extra_json"`
}

func supabaseDo(method, path string, payload interface{}, prefer string) ([]byte, error) {
	var body io.Reader
	if payload != nil {
		jsonBytes, err := json.Marshal(payload)
		if err != nil {
			return nil, err
		}
		body = bytes.NewBuffer(jsonBytes)
	}

	endpoint := fmt.Sprintf("%s%s", SupabaseRestUrl, path)
	req, err := http.NewRequest(method, endpoint, body)
	if err != nil {
		return nil, err
	}

	req.Header.Set("apikey", SupabaseAnonKey)
	req.Header.Set("Authorization", fmt.Sprintf("Bearer %s", SupabaseAnonKey))
	req.Header.Set("Content-Type", "application/json")
	if prefer != "" {
		req.Header.Set("Prefer", prefer)
	}

	resp, err := httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()

	respBytes, _ := io.ReadAll(resp.Body)
	if resp.StatusCode >= 400 {
		return nil, fmt.Errorf("supabase returned HTTP %d: %s", resp.StatusCode, string(respBytes))
	}
	return respBytes, nil
}

func isCardOrExcludedAccount(account string) bool {
	s := strings.ToLower(strings.TrimSpace(account))
	return strings.Contains(s, "tarjeta") ||
		strings.Contains(s, "card") ||
		strings.Contains(s, "visa") ||
		strings.Contains(s, "mastercard") ||
		strings.Contains(s, "rappicard") ||
		strings.Contains(s, "nu débito") ||
		strings.Contains(s, "nu debito") ||
		strings.Contains(s, "efectivo") ||
		strings.Contains(s, "cash") ||
		strings.Contains(s, "caja social")
}

func bankCanonicalKey(raw string) string {
	s := strings.ToLower(strings.TrimSpace(raw))
	switch {
	case strings.Contains(s, "rappipay"), strings.Contains(s, "rappi"):
		return "rappipay"
	case strings.Contains(s, "finandina"):
		return "finandina"
	case strings.Contains(s, "nubank"), strings.Contains(s, "nu colombia"), strings.Contains(s, "tarjeta nu"), s == "nu", strings.HasPrefix(s, "nu "), strings.Contains(s, "_nu"):
		return "nu"
	case strings.Contains(s, "plenti"):
		return "plenti"
	case strings.Contains(s, "nequi"):
		return "nequi"
	case strings.Contains(s, "daviplata"), strings.Contains(s, "davivienda"):
		return "daviplata"
	default:
		return s
	}
}

func isPrimaryFiAccount(acc fiAccount) bool {
	if acc.ExtraJSON != nil {
		if v, ok := acc.ExtraJSON["isPrimary"].(bool); ok && v {
			return true
		}
	}
	lower := strings.ToLower(acc.Name)
	return strings.Contains(lower, "principal") || strings.Contains(lower, "disponible")
}

func matchFixedIncomeAccount(bank, account string, entities []fiEntity, accounts []fiAccount) *fiAccount {
	if isCardOrExcludedAccount(account) {
		return nil
	}
	bankKey := bankCanonicalKey(bank)
	if bankKey != "rappipay" && bankKey != "finandina" && bankKey != "nu" && bankKey != "plenti" && bankKey != "nequi" && bankKey != "daviplata" {
		return nil
	}

	targetEntityIDs := make(map[string]bool)
	for _, ent := range entities {
		if bankCanonicalKey(ent.Name) == bankKey || bankCanonicalKey(ent.ID) == bankKey {
			targetEntityIDs[ent.ID] = true
		}
	}

	var entityAccounts []fiAccount
	for _, acc := range accounts {
		if acc.ID == "acc_nu_debito" || isCardOrExcludedAccount(acc.Name) {
			continue
		}
		if targetEntityIDs[acc.EntityID] || bankCanonicalKey(acc.EntityID) == bankKey {
			entityAccounts = append(entityAccounts, acc)
		}
	}
	if len(entityAccounts) == 0 {
		return nil
	}

	trimmedQuery := strings.TrimSpace(account)
	lowerQuery := strings.ToLower(trimmedQuery)

	if trimmedQuery != "" {
		for i := range entityAccounts {
			if strings.EqualFold(strings.TrimSpace(entityAccounts[i].Name), trimmedQuery) {
				acc := entityAccounts[i]
				return &acc
			}
		}
	}

	isGeneric := lowerQuery == "" ||
		strings.Contains(lowerQuery, "principal") ||
		strings.Contains(lowerQuery, "disponible") ||
		strings.Contains(lowerQuery, "general") ||
		strings.Contains(lowerQuery, "ahorros") ||
		strings.Contains(lowerQuery, "flexidigital") ||
		bankCanonicalKey(lowerQuery) == bankKey

	if trimmedQuery != "" && !isGeneric {
		for i := range entityAccounts {
			lowerName := strings.ToLower(entityAccounts[i].Name)
			if strings.Contains(lowerName, lowerQuery) || (len(lowerName) > 3 && strings.Contains(lowerQuery, lowerName)) {
				acc := entityAccounts[i]
				return &acc
			}
		}
	}

	if !isGeneric {
		return nil
	}

	if len(entityAccounts) == 1 {
		acc := entityAccounts[0]
		return &acc
	}

	var fundedPrimary *fiAccount
	var fundedAccounts []fiAccount
	var firstPrimary *fiAccount

	for i := range entityAccounts {
		acc := entityAccounts[i]
		isPrimary := isPrimaryFiAccount(acc)
		if isPrimary && firstPrimary == nil {
			firstPrimary = &acc
		}
		if acc.Balance > 0 {
			fundedAccounts = append(fundedAccounts, acc)
			if isPrimary && fundedPrimary == nil {
				fundedPrimary = &acc
			}
		}
	}

	if fundedPrimary != nil {
		return fundedPrimary
	}
	if len(fundedAccounts) == 1 {
		return &fundedAccounts[0]
	}
	if firstPrimary != nil {
		return firstPrimary
	}
	acc := entityAccounts[0]
	return &acc
}

func resolveFixedIncomeAccount(bank, account string) (*fiAccount, error) {
	if isCardOrExcludedAccount(account) {
		return nil, nil
	}
	bankKey := bankCanonicalKey(bank)
	if bankKey != "rappipay" && bankKey != "finandina" && bankKey != "nu" && bankKey != "plenti" && bankKey != "nequi" && bankKey != "daviplata" {
		return nil, nil
	}

	entBytes, err := supabaseDo("GET", fmt.Sprintf("/fi_entities?user_id=eq.%s&select=id,name", DefaultOwnerId), nil, "")
	if err != nil {
		return nil, err
	}
	var entities []fiEntity
	if err := json.Unmarshal(entBytes, &entities); err != nil {
		return nil, err
	}

	accBytes, err := supabaseDo("GET", fmt.Sprintf("/fi_accounts?user_id=eq.%s&select=id,entity_id,name,balance,currency,extra_json", DefaultOwnerId), nil, "")
	if err != nil {
		return nil, err
	}
	var accounts []fiAccount
	if err := json.Unmarshal(accBytes, &accounts); err != nil {
		return nil, err
	}

	return matchFixedIncomeAccount(bank, account, entities, accounts), nil
}

func buildFixedIncomeDescription(description, txType string) string {
	desc := strings.TrimSpace(description)
	if txType == "debit" {
		if desc == "" {
			return "Retiro automático móvil"
		}
		if strings.HasPrefix(strings.ToLower(desc), "retiro") {
			return desc
		}
		return "Retiro: " + desc
	}
	if desc == "" {
		return "Depósito automático móvil"
	}
	return desc
}

func syncFixedIncomeDirect(matchedAcc *fiAccount, cfTxId, bank, description, txType string, amount float64, rawText, budgetItemName, dateStr, timeStr string) error {
	if matchedAcc == nil || (txType != "debit" && txType != "credit") || amount <= 0 {
		return nil
	}

	signedAmount := math.Abs(amount)
	if txType == "debit" {
		signedAmount = -signedAmount
	}
	newBalance := math.Round(math.Max(0, matchedAcc.Balance+signedAmount)*100) / 100

	curr := matchedAcc.Currency
	if curr == "" {
		curr = "COP"
	}
	cat := strings.TrimSpace(budgetItemName)
	if cat == "" {
		cat = "Movimiento Móvil"
	}

	fiTxPayload := map[string]interface{}{
		"id":          "tx_cf_" + cfTxId,
		"user_id":     DefaultOwnerId,
		"account_id":  matchedAcc.ID,
		"entity_id":   matchedAcc.EntityID,
		"date":        dateStr,
		"time":        timeStr,
		"type":        txType,
		"amount":      signedAmount,
		"currency":    curr,
		"description": buildFixedIncomeDescription(description, txType),
		"category":    cat,
		"source":      "mobile_direct_fallback",
		"extra_json": map[string]interface{}{
			"cfMovementId": cfTxId,
			"rawText":      rawText,
			"bank":         bank,
		},
	}

	if _, err := supabaseDo("POST", "/fi_transactions", fiTxPayload, "return=minimal"); err != nil {
		return err
	}

	extraAcc := make(map[string]interface{})
	for k, v := range matchedAcc.ExtraJSON {
		extraAcc[k] = v
	}
	extraAcc["balance"] = newBalance

	accPatch := map[string]interface{}{
		"balance":    newBalance,
		"extra_json": extraAcc,
	}
	accPath := fmt.Sprintf("/fi_accounts?id=eq.%s&user_id=eq.%s", url.QueryEscape(matchedAcc.ID), DefaultOwnerId)
	_, err := supabaseDo("PATCH", accPath, accPatch, "return=minimal")
	return err
}

func resolveColombiaTimeFromMs(timestampMs int64) time.Time {
	if timestampMs > 0 {
		return time.UnixMilli(timestampMs).UTC().Add(-5 * time.Hour)
	}
	return time.Now().UTC().Add(-5 * time.Hour)
}

func resolvePayrollPeriod(txTime time.Time, payDay int) string {
	y, m, d := txTime.Date()
	if payDay <= 0 {
		payDay = 25
	}
	effDate := time.Date(y, m, payDay, 0, 0, 0, 0, time.UTC)
	if effDate.Weekday() == time.Saturday {
		effDate = effDate.AddDate(0, 0, -1)
	} else if effDate.Weekday() == time.Sunday {
		effDate = effDate.AddDate(0, 0, -2)
	}
	if d >= effDate.Day() {
		nextMonth := time.Date(y, m+1, 1, 0, 0, 0, 0, time.UTC)
		return nextMonth.Format("2006-01")
	}
	return txTime.Format("2006-01")
}

var (
	mobileInstallmentsRegex = regexp.MustCompile(`(?i)(\d+)\s*cuotas?`)
	mobileInterestRateRegex = regexp.MustCompile(`(?i)(\d+(?:\.\d+)?)\s*%`)
)

func extractInstallmentsFromAccount(account string) (int, string, string, float64) {
	installments := 1
	if m := mobileInstallmentsRegex.FindStringSubmatch(account); len(m) > 1 {
		if n, err := strconv.Atoi(m[1]); err == nil && n >= 1 {
			if n > 36 {
				n = 36
			}
			installments = n
		}
	}
	lowerAcc := strings.ToLower(account)
	interestType := "zero_interest"
	rateEA := 0.0
	if installments > 1 && (strings.Contains(lowerAcc, "con interés") || strings.Contains(lowerAcc, "con interes") || strings.Contains(lowerAcc, "e.a.")) && !strings.Contains(lowerAcc, "0%") {
		interestType = "standard_interest"
		if strings.Contains(lowerAcc, "rappi") {
			rateEA = 24.0
		} else {
			rateEA = 24.5
		}
		if rm := mobileInterestRateRegex.FindStringSubmatch(account); len(rm) > 1 {
			if parsedRate, err := strconv.ParseFloat(rm[1], 64); err == nil && parsedRate > 0 {
				rateEA = parsedRate
			}
		}
	}
	cleanName := strings.TrimSpace(regexp.MustCompile(`(?i)\s*\(\s*\d+\s*cuotas?[^)]*\)`).ReplaceAllString(account, ""))
	if cleanName == "" {
		cleanName = strings.TrimSpace(account)
	}
	return installments, cleanName, interestType, rateEA
}

func computeMobileMonthlyInstallment(amount float64, installments int, interestType string, rateEA float64) float64 {
	if installments <= 1 || amount <= 0 {
		return amount
	}
	if interestType != "standard_interest" || rateEA <= 0 {
		return math.Round(amount / float64(installments))
	}
	mRate := math.Pow(1.0+rateEA/100.0, 1.0/12.0) - 1.0
	if mRate <= 0 {
		return math.Round(amount / float64(installments))
	}
	pmt := (amount * mRate) / (1.0 - math.Pow(1.0+mRate, float64(-installments)))
	return math.Round(pmt)
}

// syncToSupabaseDirect inserts the transaction directly into Supabase PostgreSQL (cf_movements + fi_transactions/fi_accounts)
// as a resilient fallback when the backend webhook is unavailable or times out.
func syncToSupabaseDirect(bank, account, description, txType string, amount float64, rawText, budgetItemId, budgetItemName, budgetItemType string, timestampMs int64) error {
	txTime := resolveColombiaTimeFromMs(timestampMs) // America/Bogota (UTC-5)
	now := time.Now().UTC().Add(-5 * time.Hour)
	period := resolvePayrollPeriod(txTime, 25)
	dateStr := txTime.Format("2006-01-02")
	timeStr := txTime.Format("15:04:05")

	txId := fmt.Sprintf("cf_tx_mb_%d_%x", now.UnixNano()/int64(time.Millisecond), now.UnixNano()%0xFFFF)

	installmentsCount, cleanCardAccount, cardInterestType, cardRateEA := extractInstallmentsFromAccount(account)
	isCard := strings.Contains(strings.ToLower(account), "tarjeta") ||
		strings.Contains(strings.ToLower(account), "card") ||
		strings.Contains(strings.ToLower(account), "visa") ||
		strings.Contains(strings.ToLower(account), "mastercard") ||
		strings.Contains(strings.ToLower(account), "rappicard")

	sourceType := "fixed_pocket"
	if isCard {
		sourceType = "credit_card"
	} else if strings.Contains(strings.ToLower(account), "nomina") || strings.Contains(strings.ToLower(account), "nómina") || strings.Contains(strings.ToLower(account), "nu débito") || strings.Contains(strings.ToLower(account), "nu debito") {
		sourceType = "payroll"
	}

	targetName := account
	if targetName == "" {
		targetName = bank
	}

	matchedAcc, _ := resolveFixedIncomeAccount(bank, account)
	paymentSource := map[string]interface{}{
		"type":       sourceType,
		"targetName": targetName,
	}
	if isCard {
		cardHint := strings.ToLower(account + " " + bank + " " + rawText)
		if strings.Contains(cardHint, "rappi") || strings.Contains(cardHint, "visa") || strings.Contains(cardHint, "0681") {
			paymentSource["targetId"] = "cc_rappi"
		} else {
			paymentSource["targetId"] = "cc_nu"
		}
		paymentSource["installments"] = installmentsCount
		paymentSource["interestType"] = cardInterestType
		paymentSource["rateEA"] = cardRateEA
		if installmentsCount > 1 && cardInterestType == "standard_interest" {
			paymentSource["targetName"] = fmt.Sprintf("%s (%d cuotas %.1f%% E.A.)", cleanCardAccount, installmentsCount, cardRateEA)
		} else if installmentsCount > 1 {
			paymentSource["targetName"] = fmt.Sprintf("%s (%d cuotas 0%% MSI)", cleanCardAccount, installmentsCount)
		} else {
			paymentSource["targetName"] = cleanCardAccount
		}
	} else if sourceType == "payroll" {
		paymentSource["targetId"] = "acc_nu_debito"
	}
	if matchedAcc != nil {
		accNameLower := strings.ToLower(matchedAcc.Name)
		if matchedAcc.ID == "acc_nu_debito" || strings.Contains(accNameLower, "nómina") || strings.Contains(accNameLower, "nomina") || strings.Contains(accNameLower, "nu débito") || strings.Contains(accNameLower, "nu debito") {
			paymentSource["type"] = "payroll"
		} else {
			paymentSource["type"] = "fixed_pocket"
		}
		paymentSource["targetId"] = matchedAcc.ID
		paymentSource["targetName"] = matchedAcc.Name
	}

	rawLower := strings.ToLower(rawText + " " + description)
	targetCardPayId := ""
	if strings.HasPrefix(budgetItemId, "card_pay:") {
		targetCardPayId = strings.TrimSpace(strings.TrimPrefix(budgetItemId, "card_pay:"))
	}
	if targetCardPayId != "" {
		paySourceType := "bank"
		var paySourceAccId interface{} = nil
		if matchedAcc != nil {
			accNameLower := strings.ToLower(matchedAcc.Name)
			if matchedAcc.ID == "acc_nu_debito" || strings.Contains(accNameLower, "nómina") || strings.Contains(accNameLower, "nomina") || strings.Contains(accNameLower, "nu débito") || strings.Contains(accNameLower, "nu debito") {
				paySourceType = "payroll"
			} else {
				paySourceType = "fixed_income"
			}
			paySourceAccId = matchedAcc.ID
			targetName = matchedAcc.Name
		} else if sourceType == "payroll" {
			paySourceType = "payroll"
			paySourceAccId = "acc_nu_debito"
		}

		if err := applyMobileCreditCardPaymentInSupabase(targetCardPayId, txId, period, dateStr, timeStr, amount, paySourceType, paySourceAccId, targetName, description, rawText); err != nil {
			return err
		}
		if matchedAcc != nil {
			return syncFixedIncomeDirect(matchedAcc, txId, bank, description, "debit", amount, rawText, budgetItemName, dateStr, timeStr)
		}
		return nil
	}

	isSalaryTx := strings.EqualFold(txType, "credit") && (budgetItemId == "income_salary" || budgetItemId == "in_salary" || strings.Contains(rawLower, "citibank") || strings.Contains(strings.ToLower(budgetItemName), "salario") || strings.Contains(strings.ToLower(budgetItemName), "nómina"))
	isLoanTx := budgetItemId == "loan_receivable" || budgetItemType == "receivable" || budgetItemType == "loan"
	type mobileDebtAlloc struct {
		DebtID string
		Amount float64
	}
	targetDebtId := ""
	multiDebtAllocs := []mobileDebtAlloc{}
	if strings.HasPrefix(budgetItemId, "debt_pay_multi:") {
		rawSpec := strings.TrimSpace(strings.TrimPrefix(budgetItemId, "debt_pay_multi:"))
		for _, part := range strings.Split(rawSpec, ",") {
			kv := strings.SplitN(strings.TrimSpace(part), "=", 2)
			if len(kv) == 2 {
				dId := strings.TrimSpace(kv[0])
				if val, err := strconv.ParseFloat(strings.TrimSpace(kv[1]), 64); err == nil && dId != "" && val > 0 {
					multiDebtAllocs = append(multiDebtAllocs, mobileDebtAlloc{DebtID: dId, Amount: val})
				}
			}
		}
		if len(multiDebtAllocs) > 0 {
			targetDebtId = multiDebtAllocs[0].DebtID
		}
	} else if strings.HasPrefix(budgetItemId, "debt_pay:") {
		targetDebtId = strings.TrimSpace(strings.TrimPrefix(budgetItemId, "debt_pay:"))
	}
	isDebtCollectionTx := strings.EqualFold(txType, "credit") && !isSalaryTx && (budgetItemId == "" || budgetItemId == "debt_collection" || targetDebtId != "" || len(multiDebtAllocs) > 0)
	effectiveBudgetId := budgetItemId
	effectiveBudgetName := budgetItemName
	effectiveBudgetType := budgetItemType
	if isLoanTx {
		effectiveBudgetId = "loan_receivable"
		effectiveBudgetName = "🤝 Préstamos (Por Cobrar)"
		effectiveBudgetType = "receivable"
	} else if isSalaryTx {
		effectiveBudgetId = "in_salary"
		effectiveBudgetName = "💼 Salario Neto (Nómina)"
		effectiveBudgetType = "income"
		if description == "" || strings.EqualFold(description, "Compra Nu") || strings.EqualFold(description, "Abono bancario") {
			if strings.Contains(rawLower, "citibank") {
				description = "Pago de Nómina (Banco Citibank)"
			} else {
				description = "Pago de Nómina"
			}
		}
	} else if isDebtCollectionTx {
		effectiveBudgetId = "debt_collection"
		if targetDebtId != "" && strings.TrimSpace(budgetItemName) != "" {
			effectiveBudgetName = budgetItemName
		} else {
			effectiveBudgetName = "💸 Deudas Pagadas (Cobro de Préstamo)"
		}
		effectiveBudgetType = "income"
	}

	extraMap := map[string]interface{}{
		"source":      "kpital_mobile_direct",
		"rawText":     rawText,
		"bank":        bank,
		"account":     account,
		"timestampMs": timestampMs,
	}
	if isLoanTx {
		extraMap["isLoan"] = true
		extraMap["loanAmount"] = amount
		extraMap["loanRecipient"] = description
		extraMap["loanStatus"] = "pending"
	} else if isDebtCollectionTx {
		extraMap["isDebtCollection"] = true
		extraMap["isDebtPayment"] = true
		extraMap["budgetItemId"] = effectiveBudgetId
		extraMap["budgetItemName"] = effectiveBudgetName
		extraMap["budgetItemType"] = effectiveBudgetType
		if targetDebtId != "" {
			extraMap["debtId"] = targetDebtId
		}
		if len(multiDebtAllocs) > 0 {
			distJson := make([]map[string]interface{}, 0, len(multiDebtAllocs))
			totalAllocated := 0.0
			for _, a := range multiDebtAllocs {
				distJson = append(distJson, map[string]interface{}{
					"debtId": a.DebtID,
					"amount": a.Amount,
				})
				totalAllocated += a.Amount
			}
			extraMap["debtDistributions"] = distJson
			if excess := math.Round((amount-totalAllocated)*100) / 100; excess > 0 {
				extraMap["overpaymentExcess"] = excess
			}
		}
	}

	payload := map[string]interface{}{
		"id":                  txId,
		"user_id":             DefaultOwnerId,
		"period":              period,
		"date":                dateStr,
		"time":                timeStr,
		"type":                txType,
		"amount":              amount,
		"currency":            "COP",
		"description":         description,
		"budget_item_id":      effectiveBudgetId,
		"budget_item_name":    effectiveBudgetName,
		"budget_item_type":    effectiveBudgetType,
		"is_loan":             isLoanTx,
		"payment_source_json": paymentSource,
		"extra_json":          extraMap,
	}
	if targetDebtId != "" {
		payload["debt_id"] = targetDebtId
	}

	if _, err := supabaseDo("POST", "/cf_movements", payload, "return=minimal"); err != nil {
		return err
	}

	if len(multiDebtAllocs) > 0 {
		for _, alloc := range multiDebtAllocs {
			_ = applyMobileDebtPaymentInSupabase(alloc.DebtID, txId, alloc.Amount, dateStr, targetName, description)
		}
	} else if targetDebtId != "" && amount > 0 {
		_ = applyMobileDebtPaymentInSupabase(targetDebtId, txId, amount, dateStr, targetName, description)
	}

	if isCard && strings.EqualFold(txType, "debit") {
		cardId, _ := paymentSource["targetId"].(string)
		if cardId == "" {
			cardId = "cc_nu"
		}
		monthlyInstallment := computeMobileMonthlyInstallment(amount, installmentsCount, cardInterestType, cardRateEA)
		cpId := "cp_" + strings.TrimPrefix(txId, "cf_")
		cpPayload := map[string]interface{}{
			"id":                  cpId,
			"user_id":             DefaultOwnerId,
			"card_id":             cardId,
			"description":         description,
			"total_amount":        amount,
			"installments_count":  installmentsCount,
			"monthly_installment": monthlyInstallment,
			"start_period":        period,
			"date":                dateStr,
			"extra_json": map[string]interface{}{
				"id":                 cpId,
				"cardId":             cardId,
				"description":        description,
				"amount":             amount,
				"totalAmount":        amount,
				"installmentsCount":  installmentsCount,
				"monthlyInstallment": monthlyInstallment,
				"interestType":       cardInterestType,
				"rateEA":             cardRateEA,
				"startPeriod":        period,
				"date":               dateStr,
				"budgetItemId":       effectiveBudgetId,
				"budgetItemName":     effectiveBudgetName,
				"budgetItemType":     effectiveBudgetType,
			},
		}
		_, _ = supabaseDo("POST", "/cf_credit_purchases", cpPayload, "return=minimal")

		// Immediately reflect the purchase in cf_credit_cards.used_limit so mobile & web stay 100% synced
		if cardBytes, errCard := supabaseDo("GET", fmt.Sprintf("/cf_credit_cards?id=eq.%s&user_id=eq.%s", url.QueryEscape(cardId), DefaultOwnerId), nil, ""); errCard == nil {
			var cardRows []struct {
				ID        string                 `json:"id"`
				UsedLimit float64                `json:"used_limit"`
				ExtraJSON map[string]interface{} `json:"extra_json"`
			}
			if json.Unmarshal(cardBytes, &cardRows) == nil && len(cardRows) > 0 {
				c := cardRows[0]
				nowIso := time.Now().UTC().Format(time.RFC3339)
				newUsed := math.Round((c.UsedLimit+amount)*100) / 100
				extraCard := make(map[string]interface{})
				for k, v := range c.ExtraJSON {
					extraCard[k] = v
				}
				extraCard["usedLimit"] = newUsed
				extraCard["updatedAt"] = nowIso
				patchCard := map[string]interface{}{
					"used_limit": newUsed,
					"extra_json": extraCard,
					"updated_at": nowIso,
				}
				_, _ = supabaseDo("PATCH", fmt.Sprintf("/cf_credit_cards?id=eq.%s&user_id=eq.%s", url.QueryEscape(cardId), DefaultOwnerId), patchCard, "return=minimal")
			}
		}
	}

	if matchedAcc != nil {
		return syncFixedIncomeDirect(matchedAcc, txId, bank, description, txType, amount, rawText, budgetItemName, dateStr, timeStr)
	}
	return nil
}

func applyMobileDebtPaymentInSupabase(debtId, movementId string, amount float64, dateStr, paymentMethod, description string) error {
	debtBytes, err := supabaseDo("GET", fmt.Sprintf("/cf_debts?id=eq.%s&user_id=eq.%s", url.QueryEscape(debtId), DefaultOwnerId), nil, "")
	if err != nil {
		return err
	}
	var debtRows []struct {
		ID               string                   `json:"id"`
		OriginMovementID string                   `json:"origin_movement_id"`
		Debtor           string                   `json:"debtor"`
		Creditor         string                   `json:"creditor"`
		Concept          string                   `json:"concept"`
		TotalAmount      float64                  `json:"total_amount"`
		RemainingAmount  float64                  `json:"remaining_amount"`
		Status           string                   `json:"status"`
		PaymentsLogJSON  []map[string]interface{} `json:"payments_log_json"`
		ExtraJSON        map[string]interface{}   `json:"extra_json"`
	}
	if err := json.Unmarshal(debtBytes, &debtRows); err != nil || len(debtRows) == 0 {
		return err
	}
	debt := debtRows[0]
	curRem := debt.RemainingAmount
	if curRem <= 0 && debt.TotalAmount > 0 && debt.Status != "paid" {
		curRem = debt.TotalAmount
	}
	newRem := math.Max(0, curRem-amount)
	newStatus := "active"
	if newRem <= 0 {
		newStatus = "paid"
	}

	nowIso := time.Now().UTC().Format(time.RFC3339)
	newLog := map[string]interface{}{
		"id":            fmt.Sprintf("pay_debt_%s_%s", movementId, debtId),
		"movementId":    movementId,
		"date":          dateStr,
		"amount":        amount,
		"paymentMethod": paymentMethod,
		"note":          fmt.Sprintf("Abono registrado desde Kpital Mobile (%s)", description),
		"createdAt":     nowIso,
	}
	nextLogs := append([]map[string]interface{}{newLog}, debt.PaymentsLogJSON...)
	extraDebt := make(map[string]interface{})
	for k, v := range debt.ExtraJSON {
		extraDebt[k] = v
	}
	extraDebt["remainingAmount"] = newRem
	extraDebt["status"] = newStatus
	extraDebt["paymentsLog"] = nextLogs

	patchDebt := map[string]interface{}{
		"remaining_amount":  newRem,
		"status":            newStatus,
		"payments_log_json": nextLogs,
		"extra_json":        extraDebt,
		"updated_at":        nowIso,
	}
	_, _ = supabaseDo("PATCH", fmt.Sprintf("/cf_debts?id=eq.%s&user_id=eq.%s", url.QueryEscape(debtId), DefaultOwnerId), patchDebt, "return=minimal")

	linkedExpId := debt.OriginMovementID
	if linkedExpId == "" && extraDebt["linkedExpenseId"] != nil {
		if s, ok := extraDebt["linkedExpenseId"].(string); ok {
			linkedExpId = s
		}
	}
	if linkedExpId == "" && strings.HasPrefix(debtId, "debt_tx_") {
		linkedExpId = strings.TrimPrefix(debtId, "debt_tx_")
	}
	if linkedExpId != "" {
		movBytes, errMov := supabaseDo("GET", fmt.Sprintf("/cf_movements?id=eq.%s&user_id=eq.%s", url.QueryEscape(linkedExpId), DefaultOwnerId), nil, "")
		if errMov == nil {
			var movRows []struct {
				ID        string                 `json:"id"`
				Amount    float64                `json:"amount"`
				ExtraJSON map[string]interface{} `json:"extra_json"`
			}
			if json.Unmarshal(movBytes, &movRows) == nil && len(movRows) > 0 {
				orig := movRows[0]
				extraOrig := make(map[string]interface{})
				for k, v := range orig.ExtraJSON {
					extraOrig[k] = v
				}
				var curStls []interface{}
				if existingStls, ok := extraOrig["settlements"].([]interface{}); ok {
					curStls = existingStls
				}
				newStl := map[string]interface{}{
					"id":         "stl_" + movementId,
					"movementId": movementId,
					"date":       dateStr,
					"amount":     amount,
					"targetName": paymentMethod,
					"note":       fmt.Sprintf("Abono de %s (Kpital Mobile)", debt.Debtor),
					"settledAt":  nowIso,
				}
				nextStls := append([]interface{}{newStl}, curStls...)
				extraOrig["settlements"] = nextStls
				extraOrig["remainingLoan"] = newRem
				if newRem <= 0 {
					extraOrig["loanStatus"] = "settled"
				} else {
					extraOrig["loanStatus"] = "partially_settled"
				}
				_, _ = supabaseDo("PATCH", fmt.Sprintf("/cf_movements?id=eq.%s&user_id=eq.%s", url.QueryEscape(linkedExpId), DefaultOwnerId), map[string]interface{}{
					"extra_json": extraOrig,
					"updated_at": nowIso,
				}, "return=minimal")
			}
		}
	}
	return nil
}

func applyMobileCreditCardPaymentInSupabase(cardId, movementId, period, dateStr, timeStr string, amount float64, sourceType string, sourceAccountId interface{}, sourceAccountName, description, rawText string) error {
	cardName := cardId
	currentUsed := 0.0
	prevOffset := 0.0
	extraCard := make(map[string]interface{})

	cardBytes, err := supabaseDo("GET", fmt.Sprintf("/cf_credit_cards?id=eq.%s&user_id=eq.%s", url.QueryEscape(cardId), DefaultOwnerId), nil, "")
	if err == nil {
		var cardRows []struct {
			ID        string                 `json:"id"`
			Name      string                 `json:"name"`
			UsedLimit float64                `json:"used_limit"`
			ExtraJSON map[string]interface{} `json:"extra_json"`
		}
		if json.Unmarshal(cardBytes, &cardRows) == nil && len(cardRows) > 0 {
			c := cardRows[0]
			if strings.TrimSpace(c.Name) != "" {
				cardName = c.Name
			}
			currentUsed = c.UsedLimit
			for k, v := range c.ExtraJSON {
				extraCard[k] = v
			}
			if off, ok := extraCard["calibrationOffset"].(float64); ok {
				prevOffset = off
			}
		}
	}

	nowIso := time.Now().UTC().Format(time.RFC3339)
	newUsed := math.Max(0, math.Round((currentUsed-amount)*100)/100)
	if newUsed > 0 && newUsed < 1 {
		newUsed = 0
	}
	newOffset := math.Round((prevOffset-amount)*100) / 100
	// Derive calibrationOffset directly from total purchases so paying off a card
	// can NEVER leave a hidden negative offset hole that swallows future purchases.
	if cpBytes, errCp := supabaseDo("GET", fmt.Sprintf("/cf_credit_purchases?card_id=eq.%s&user_id=eq.%s&select=total_amount,extra_json", url.QueryEscape(cardId), DefaultOwnerId), nil, ""); errCp == nil {
		var cpRows []struct {
			TotalAmount float64                `json:"total_amount"`
			ExtraJSON   map[string]interface{} `json:"extra_json"`
		}
		if json.Unmarshal(cpBytes, &cpRows) == nil && len(cpRows) > 0 {
			totalPurchases := 0.0
			for _, cp := range cpRows {
				amt := cp.TotalAmount
				if amt <= 0 && cp.ExtraJSON != nil {
					if v, ok := cp.ExtraJSON["totalAmount"].(float64); ok && v > 0 {
						amt = v
					} else if v, ok := cp.ExtraJSON["amount"].(float64); ok && v > 0 {
						amt = v
					}
				}
				totalPurchases += amt
			}
			newOffset = math.Round((newUsed-totalPurchases)*100) / 100
		}
	}
	extraCard["usedLimit"] = newUsed
	extraCard["calibrationOffset"] = newOffset
	extraCard["updatedAt"] = nowIso

	payId := "pay_" + strings.TrimPrefix(movementId, "cf_")
	noteText := strings.TrimSpace(rawText)
	if noteText == "" {
		noteText = strings.TrimSpace(description)
	}
	payDesc := fmt.Sprintf("Pago %s (Kpital Mobile)", cardName)

	extraPay := map[string]interface{}{
		"id":                payId,
		"cardId":            cardId,
		"cardName":          cardName,
		"period":            period,
		"amount":            amount,
		"currency":          "COP",
		"date":              dateStr,
		"time":              timeStr,
		"description":       payDesc,
		"sourceType":        sourceType,
		"sourceAccountId":   sourceAccountId,
		"sourceAccount":     sourceAccountName,
		"sourceAccountName": sourceAccountName,
		"budgetDeductions":  []interface{}{},
		"notes":             noteText,
		"createdAt":         nowIso,
	}

	payPayload := map[string]interface{}{
		"id":                     payId,
		"user_id":                DefaultOwnerId,
		"card_id":                cardId,
		"card_name":              cardName,
		"period":                 period,
		"amount":                 amount,
		"date":                   dateStr,
		"time":                   timeStr,
		"source_type":            sourceType,
		"source_account_id":      sourceAccountId,
		"source_account_name":    sourceAccountName,
		"budget_deductions_json": []interface{}{},
		"notes":                  noteText,
		"extra_json":             extraPay,
		"created_at":             nowIso,
	}

	if _, err := supabaseDo("POST", "/cf_credit_payments", payPayload, "return=minimal"); err != nil {
		return err
	}

	patchCard := map[string]interface{}{
		"used_limit": newUsed,
		"extra_json": extraCard,
		"updated_at": nowIso,
	}
	_, _ = supabaseDo("PATCH", fmt.Sprintf("/cf_credit_cards?id=eq.%s&user_id=eq.%s", url.QueryEscape(cardId), DefaultOwnerId), patchCard, "return=minimal")
	return nil
}

// SendTransactionWithRubroToBackend dispatches the user-confirmed transaction with both pocket and budget item (rubro).
func SendTransactionWithRubroToBackend(bank, account, description, txType string, amount float64, rawText, budgetItemId, budgetItemName, budgetItemType string) string {
	return SendTransactionWithTimestampToBackend(bank, account, description, txType, amount, rawText, budgetItemId, budgetItemName, budgetItemType, 0)
}

// SendTransactionWithTimestampToBackend dispatches the user-confirmed transaction preserving the exact original capture timestamp from Kpital Mobile.
// Writes directly to Supabase PostgreSQL (SSOT) so budget_item_id, budget_item_name, budget_item_type, and timestampMs are never stripped by legacy webhook servers.
func SendTransactionWithTimestampToBackend(bank, account, description, txType string, amount float64, rawText, budgetItemId, budgetItemName, budgetItemType string, timestampMs int64) string {
	errDirect := syncToSupabaseDirect(bank, account, description, txType, amount, rawText, budgetItemId, budgetItemName, budgetItemType, timestampMs)
	if errDirect == nil {
		return `{"success":true,"message":"Movimiento y rubro registrados directamente en Kpital Supabase"}`
	}

	cfgLock.RLock()
	currentCfg := appConfig
	cfgLock.RUnlock()

	txTime := resolveColombiaTimeFromMs(timestampMs)
	dateStr := txTime.Format("2006-01-02")
	timeStr := txTime.Format("15:04:05")

	endpoint := fmt.Sprintf("%s/api/webhooks/mobile-transaction", currentCfg.ApiUrl)

	payload := map[string]interface{}{
		"entity":           bank,
		"account":          account,
		"amount":           amount,
		"description":      description,
		"type":             txType,
		"date":             dateStr,
		"time":             timeStr,
		"timestamp_ms":     timestampMs,
		"raw_text":         rawText,
		"budget_item_id":   budgetItemId,
		"budget_item_name": budgetItemName,
		"budget_item_type": budgetItemType,
	}

	jsonBytes, err := json.Marshal(payload)
	if err != nil {
		return fmt.Sprintf(`{"success":false,"message":"%v"}`, errDirect)
	}

	req, err := http.NewRequest("POST", endpoint, bytes.NewBuffer(jsonBytes))
	if err != nil {
		return fmt.Sprintf(`{"success":false,"message":"%v"}`, errDirect)
	}

	req.Header.Set("Content-Type", "application/json")
	if currentCfg.WebhookSecret != "" {
		req.Header.Set("X-Webhook-Secret", currentCfg.WebhookSecret)
	} else {
		req.Header.Set("X-Webhook-Secret", "titanes_sec_e8b919f4088a53e6b4d32091c6e1a4e2")
	}
	if currentCfg.UserToken != "" {
		req.Header.Set("Authorization", fmt.Sprintf("Bearer %s", currentCfg.UserToken))
	}

	resp, err := httpClient.Do(req)
	if err != nil {
		return fmt.Sprintf(`{"success":false,"message":"%v"}`, errDirect)
	}
	defer resp.Body.Close()

	bodyBytes, _ := io.ReadAll(resp.Body)
	return string(bodyBytes)
}

// FetchMobileBudgetItems retrieves all Cash Flow budget items (rubros) categorized by pillar directly from Supabase PostgREST.
func FetchMobileBudgetItems() string {
	// Direct Supabase PostgREST (SSOT)
	supabaseUrl := fmt.Sprintf("%s/cf_budget_envelopes?user_id=eq.%s&select=pillar,id,name,amount", SupabaseRestUrl, DefaultOwnerId)
	sReq, err := http.NewRequest("GET", supabaseUrl, nil)
	if err != nil {
		return `{"success":false,"wealth":[],"needs":[],"wants":[]}`
	}
	sReq.Header.Set("apikey", SupabaseAnonKey)
	sReq.Header.Set("Authorization", fmt.Sprintf("Bearer %s", SupabaseAnonKey))
	sReq.Header.Set("Accept", "application/json")

	sResp, err := httpClient.Do(sReq)
	if err != nil {
		return `{"success":false,"wealth":[],"needs":[],"wants":[]}`
	}
	defer sResp.Body.Close()

	if sResp.StatusCode != http.StatusOK {
		return `{"success":false,"wealth":[],"needs":[],"wants":[]}`
	}

	var rows []struct {
		Pillar string  `json:"pillar"`
		ID     string  `json:"id"`
		Name   string  `json:"name"`
		Amount float64 `json:"amount"`
	}
	if err := json.NewDecoder(sResp.Body).Decode(&rows); err != nil {
		return `{"success":false,"wealth":[],"needs":[],"wants":[]}`
	}

	wealth := []map[string]interface{}{}
	needs := []map[string]interface{}{}
	wants := []map[string]interface{}{
		{
			"id":     "want_gastos_hormiga",
			"name":   "Gastos Hormiga",
			"icon":   "🐜",
			"amount": 0.0,
			"pillar": "wants",
		},
	}

	seen := map[string]bool{
		"wants:want_gastos_hormiga": true,
	}
	for _, r := range rows {
		key := fmt.Sprintf("%s:%s", r.Pillar, r.ID)
		if seen[key] {
			continue
		}
		seen[key] = true
		item := map[string]interface{}{
			"id":     r.ID,
			"name":   r.Name,
			"amount": r.Amount,
			"pillar": r.Pillar,
		}
		switch r.Pillar {
		case "wealth":
			wealth = append(wealth, item)
		case "needs":
			needs = append(needs, item)
		case "wants":
			wants = append(wants, item)
		}
	}

	// Also fetch active receivable debts from cf_debts so Kpital Mobile can assign incoming debt repayments in 1 tap
	activeDebts := []map[string]interface{}{}
	if debtBytes, errDebts := supabaseDo("GET", fmt.Sprintf("/cf_debts?user_id=eq.%s&select=id,debtor,creditor,concept,total_amount,remaining_amount,status,debt_type", DefaultOwnerId), nil, ""); errDebts == nil {
		var dRows []struct {
			ID              string  `json:"id"`
			Debtor          string  `json:"debtor"`
			Creditor        string  `json:"creditor"`
			Concept         string  `json:"concept"`
			TotalAmount     float64 `json:"total_amount"`
			RemainingAmount float64 `json:"remaining_amount"`
			Status          string  `json:"status"`
			DebtType        string  `json:"debt_type"`
		}
		if json.Unmarshal(debtBytes, &dRows) == nil {
			for _, d := range dRows {
				if d.Status == "paid" || d.RemainingAmount <= 0 {
					continue
				}
				person := strings.TrimSpace(d.Debtor)
				if person == "" {
					person = strings.TrimSpace(d.Creditor)
				}
				if person == "" {
					person = "Deudor"
				}
				cleanConcept := strings.TrimSpace(d.Concept)
				cleanConcept = strings.TrimPrefix(cleanConcept, "Préstamo: ")
				if len(cleanConcept) > 34 {
					cleanConcept = cleanConcept[:34] + "..."
				}
				label := fmt.Sprintf("%s • Resta %s", person, formatCopDots(d.RemainingAmount))
				if cleanConcept != "" && !strings.EqualFold(cleanConcept, person) {
					label = fmt.Sprintf("%s • Resta %s (%s)", person, formatCopDots(d.RemainingAmount), cleanConcept)
				}
				activeDebts = append(activeDebts, map[string]interface{}{
					"id":              "debt_pay:" + d.ID,
					"debtId":          d.ID,
					"debtor":          person,
					"name":            label,
					"icon":            "🤝",
					"remainingAmount": d.RemainingAmount,
				})
			}
		}
	}

	// Also fetch credit cards from cf_credit_cards so Kpital Mobile can assign credit card payments in 1 tap
	creditCards := []map[string]interface{}{}
	if cardBytes, errCards := supabaseDo("GET", fmt.Sprintf("/cf_credit_cards?user_id=eq.%s&select=id,name,used_limit,total_limit,extra_json", DefaultOwnerId), nil, ""); errCards == nil {
		var cRows []struct {
			ID         string                 `json:"id"`
			Name       string                 `json:"name"`
			UsedLimit  float64                `json:"used_limit"`
			TotalLimit float64                `json:"total_limit"`
			ExtraJSON  map[string]interface{} `json:"extra_json"`
		}
		if json.Unmarshal(cardBytes, &cRows) == nil {
			for _, c := range cRows {
				cName := strings.TrimSpace(c.Name)
				if cName == "" {
					cName = c.ID
				}
				icon := "💳"
				if c.ExtraJSON != nil {
					if ic, ok := c.ExtraJSON["icon"].(string); ok && strings.TrimSpace(ic) != "" {
						icon = ic
					}
				}
				label := fmt.Sprintf("%s • Deuda %s", cName, formatCopDots(c.UsedLimit))
				if c.UsedLimit <= 0 {
					label = fmt.Sprintf("%s • Al día ($0)", cName)
				}
				creditCards = append(creditCards, map[string]interface{}{
					"id":        "card_pay:" + c.ID,
					"cardId":    c.ID,
					"cardName":  cName,
					"name":      label,
					"icon":      icon,
					"usedLimit": c.UsedLimit,
				})
			}
		}
	}

	out := map[string]interface{}{
		"success": true,
		"wealth":  wealth,
		"needs":   needs,
		"wants":   wants,
		"debts":   activeDebts,
		"cards":   creditCards,
	}
	bytesOut, _ := json.Marshal(out)
	return string(bytesOut)
}

func formatCopDots(val float64) string {
	n := int64(math.Round(val))
	sign := ""
	if n < 0 {
		sign = "-"
		n = -n
	}
	s := fmt.Sprintf("%d", n)
	if len(s) <= 3 {
		return "$" + sign + s
	}
	var parts []string
	for len(s) > 3 {
		parts = append([]string{s[len(s)-3:]}, parts...)
		s = s[:len(s)-3]
	}
	if s != "" {
		parts = append([]string{s}, parts...)
	}
	return "$" + sign + strings.Join(parts, ".")
}

// FetchMobilePockets retrieves live accounts, pockets, and credit cards directly from Supabase first
// (fast, always up-to-date balances & credit limits), falling back to Render backend if needed.
func FetchMobilePockets(bank, txType string) string {
	entBytes, errEnt := supabaseDo("GET", fmt.Sprintf("/fi_entities?user_id=eq.%s&select=id,name", DefaultOwnerId), nil, "")
	accBytes, errAcc := supabaseDo("GET", fmt.Sprintf("/fi_accounts?user_id=eq.%s&select=id,entity_id,name,balance,currency,extra_json", DefaultOwnerId), nil, "")
	cardBytes, errCard := supabaseDo("GET", fmt.Sprintf("/cf_credit_cards?user_id=eq.%s&select=id,name,used_limit,total_limit,extra_json", DefaultOwnerId), nil, "")

	if errEnt == nil && errAcc == nil {
		var entities []fiEntity
		var accounts []fiAccount
		_ = json.Unmarshal(entBytes, &entities)
		_ = json.Unmarshal(accBytes, &accounts)

		type cfCardRow struct {
			ID         string                 `json:"id"`
			Name       string                 `json:"name"`
			UsedLimit  float64                `json:"used_limit"`
			TotalLimit float64                `json:"total_limit"`
			ExtraJSON  map[string]interface{} `json:"extra_json"`
		}
		var cards []cfCardRow
		if errCard == nil {
			_ = json.Unmarshal(cardBytes, &cards)
		}

		bankLower := strings.ToLower(strings.TrimSpace(bank))
		isAllBanks := bankLower == "" ||
			bankLower == "all" ||
			bankLower == "todas" ||
			bankLower == "todos" ||
			strings.Contains(bankLower, "google wallet") ||
			strings.Contains(bankLower, "billetera") ||
			strings.Contains(bankLower, "google pay") ||
			bankLower == "gpay"

		bankKey := bankCanonicalKey(bank)
		targetEntIDs := make(map[string]bool)
		for _, e := range entities {
			if isAllBanks || bankCanonicalKey(e.Name) == bankKey || bankCanonicalKey(e.ID) == bankKey {
				targetEntIDs[e.ID] = true
			}
		}

		primaryPockets := []string{}
		primaryNames := []string{}
		cardPockets := []string{}
		cardNames := []string{}
		otherPockets := []string{}
		otherNames := []string{}
		seenCardNames := make(map[string]bool)

		// 1. Credit Cards matching this bank (or all cards for Google Wallet / global)
		for _, c := range cards {
			cName := strings.TrimSpace(c.Name)
			if cName == "" {
				cName = c.ID
			}
			cKeyName := bankCanonicalKey(cName)
			cKeyID := bankCanonicalKey(c.ID)
			matchesCard := isAllBanks ||
				(bankKey != "" && (cKeyName == bankKey || cKeyID == bankKey)) ||
				(bankLower != "" && strings.Contains(strings.ToLower(cName), bankLower))
			if matchesCard {
				availLim := math.Max(0, c.TotalLimit-c.UsedLimit)
				cardPockets = append(cardPockets, fmt.Sprintf("💳 %s (Cupo libre: %s)", cName, formatCopDots(availLim)))
				cardNames = append(cardNames, cName)
				seenCardNames[strings.ToLower(cName)] = true
			}
		}

		// 2. Accounts & Savings Pockets matching this bank (skipping duplicate card names)
		for _, a := range accounts {
			if !(isAllBanks || targetEntIDs[a.EntityID] || (bankKey != "" && bankCanonicalKey(a.EntityID) == bankKey)) {
				continue
			}
			if seenCardNames[strings.ToLower(strings.TrimSpace(a.Name))] {
				continue
			}
			if isPrimaryFiAccount(a) {
				primaryPockets = append(primaryPockets, fmt.Sprintf("⭐ %s (%s)", a.Name, formatCopDots(a.Balance)))
				primaryNames = append(primaryNames, a.Name)
			} else {
				otherPockets = append(otherPockets, fmt.Sprintf("📦 %s (%s)", a.Name, formatCopDots(a.Balance)))
				otherNames = append(otherNames, a.Name)
			}
		}

		pockets := []string{}
		pocketNames := []string{}
		pockets = append(pockets, primaryPockets...)
		pocketNames = append(pocketNames, primaryNames...)
		pockets = append(pockets, cardPockets...)
		pocketNames = append(pocketNames, cardNames...)
		pockets = append(pockets, otherPockets...)
		pocketNames = append(pocketNames, otherNames...)

		if len(pockets) > 0 {
			pockets = append(pockets, "❌ Ignorar / Cancelar")
			pocketNames = append(pocketNames, "Ignorar / Cancelar")
			out := map[string]interface{}{
				"success":      true,
				"pockets":      pockets,
				"pocket_names": pocketNames,
			}
			b, _ := json.Marshal(out)
			return string(b)
		}
	}

	// Fallback to Render backend if Supabase failed or returned empty
	cfgLock.RLock()
	currentCfg := appConfig
	cfgLock.RUnlock()

	params := url.Values{}
	params.Set("bank", bank)
	params.Set("tx_type", txType)

	endpoint := fmt.Sprintf("%s/api/webhooks/mobile-pockets?%s", currentCfg.ApiUrl, params.Encode())
	req, err := http.NewRequest("GET", endpoint, nil)
	if err == nil {
		if currentCfg.WebhookSecret != "" {
			req.Header.Set("X-Webhook-Secret", currentCfg.WebhookSecret)
		} else {
			req.Header.Set("X-Webhook-Secret", "titanes_sec_e8b919f4088a53e6b4d32091c6e1a4e2")
		}
		if currentCfg.UserToken != "" {
			req.Header.Set("Authorization", fmt.Sprintf("Bearer %s", currentCfg.UserToken))
		}

		resp, err := fastDialogClient.Do(req)
		if err == nil && resp.StatusCode == http.StatusOK {
			defer resp.Body.Close()
			bodyBytes, _ := io.ReadAll(resp.Body)
			return string(bodyBytes)
		}
	}

	return `{"success":false,"pockets":[]}`
}

// LoginToKpital authenticates the user directly against the Kpital API and returns token & profile.
func LoginToKpital(email, password string) string {
	cfgLock.RLock()
	apiUrl := appConfig.ApiUrl
	cfgLock.RUnlock()

	endpoint := fmt.Sprintf("%s/api/auth/login", apiUrl)
	payload := map[string]string{
		"email":    email,
		"password": password,
	}

	jsonBytes, _ := json.Marshal(payload)
	req, err := http.NewRequest("POST", endpoint, bytes.NewBuffer(jsonBytes))
	if err != nil {
		return fmt.Sprintf(`{"success":false,"message":"%v"}`, err)
	}
	req.Header.Set("Content-Type", "application/json")

	resp, err := httpClient.Do(req)
	if err != nil {
		return fmt.Sprintf(`{"success":false,"message":"%v"}`, err)
	}
	defer resp.Body.Close()

	bodyBytes, _ := io.ReadAll(resp.Body)
	return string(bodyBytes)
}

// syncTransactionToBackend sends the parsed notification payload to Kpital.
func syncTransactionToBackend(cfg Config, raw models.RawNotification, parsed *models.ParsedTransaction) error {
	endpoint := fmt.Sprintf("%s/api/webhooks/mobile-transaction", cfg.ApiUrl)

	tsMs := raw.Timestamp.UnixMilli()
	txTime := resolveColombiaTimeFromMs(tsMs)

	payload := map[string]interface{}{
		"entity":       parsed.Bank,
		"account":      parsed.Account,
		"amount":       parsed.Amount,
		"description":  parsed.Description,
		"type":         string(parsed.Type),
		"date":         txTime.Format("2006-01-02"),
		"time":         txTime.Format("15:04:05"),
		"timestamp_ms": tsMs,
		"raw_text":     raw.Text,
	}

	jsonBytes, err := json.Marshal(payload)
	if err != nil {
		return err
	}

	req, err := http.NewRequest("POST", endpoint, bytes.NewBuffer(jsonBytes))
	if err != nil {
		return err
	}

	req.Header.Set("Content-Type", "application/json")
	if cfg.WebhookSecret != "" {
		req.Header.Set("X-Webhook-Secret", cfg.WebhookSecret)
	} else {
		req.Header.Set("X-Webhook-Secret", "titanes_sec_e8b919f4088a53e6b4d32091c6e1a4e2")
	}
	if cfg.UserToken != "" {
		req.Header.Set("Authorization", fmt.Sprintf("Bearer %s", cfg.UserToken))
	}

	resp, err := httpClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()

	if resp.StatusCode >= 400 {
		respBody, _ := io.ReadAll(resp.Body)
		return fmt.Errorf("HTTP %d: %s", resp.StatusCode, string(respBody))
	}

	return nil
}
