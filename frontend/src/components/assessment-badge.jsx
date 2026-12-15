import * as PropTypes from 'prop-types';
import {Icon, Label, Popup} from 'semantic-ui-react';

// Colour by how much the volunteer should worry about this request
const CONCERN_COLOR = {NONE: 'green', LOW: 'yellow', HIGH: 'red', UNKNOWN: 'grey'};

/**
 * The AI assessment of what an adopter wrote. Only employees get one from the backend, so no assessment means
 * "show nothing"; PENDING means the pipeline has not finished yet. The assessment is advice, not a decision.
 */
export default function AssessmentBadge({assessment}) {
    if (!assessment) {
        return null;
    }
    if (assessment.status !== 'ASSESSED') {
        return <Label size="mini" basic className="assessment-badge assessment-pending"><Icon name="spinner" loading/>assessing</Label>;
    }
    const label = (
        <Label size="mini" color={CONCERN_COLOR[assessment.concern] || 'grey'} className="assessment-badge assessment-done">
            {assessment.fit} fit
            <Label.Detail>{assessment.concern} concern</Label.Detail>
        </Label>
    );
    return (
        <Popup trigger={label} wide="very" position="top center" hoverable>
            <Popup.Header>AI assessment (advice only)</Popup.Header>
            <Popup.Content className="assessment-details">
                <p>{assessment.summary}</p>
                {assessment.flags.length > 0 && (<>
                    <strong>Flags</strong>
                    <ul>{assessment.flags.map(flag => <li key={flag}>{flag}</li>)}</ul>
                </>)}
                {assessment.followUps.length > 0 && (<>
                    <strong>Questions to ask</strong>
                    <ul>{assessment.followUps.map(question => <li key={question}>{question}</li>)}</ul>
                </>)}
            </Popup.Content>
        </Popup>
    );
}

AssessmentBadge.propTypes = {
    assessment: PropTypes.shape({
        status: PropTypes.string.isRequired,
        summary: PropTypes.string,
        fit: PropTypes.string,
        concern: PropTypes.string,
        flags: PropTypes.arrayOf(PropTypes.string),
        followUps: PropTypes.arrayOf(PropTypes.string),
    }),
};
